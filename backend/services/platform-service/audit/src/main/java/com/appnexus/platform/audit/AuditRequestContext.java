package com.appnexus.platform.audit;

import java.util.UUID;

/** 保存 Servlet 请求内的审计关联值。请求键独立于可跨请求传播的 traceId。 */
public final class AuditRequestContext implements AutoCloseable {
    private static final ThreadLocal<AuditRequestContext> CURRENT = new ThreadLocal<>();
    private final AuditRequestContext previous;
    private final String requestKey = UUID.randomUUID().toString();
    private final String traceId;
    private boolean recorded;
    private Attempt attempt;
    private WriteOperation writeOperation;
    private String reasonCode;

    /** 已识别的可信操作身份。平台代管失败归平台域，目标租户不来自 URL。 */
    public record Attempt(String operation, UUID actor, UUID tenant) {}

    /** 单个失败请求的最小审计载荷。耗时单位为毫秒，状态为 HTTP 4xx 或 5xx。 */
    public record Failure(String requestKey, String traceId, Attempt attempt, String outcome,
                          String reasonCode, int status, long elapsedMs) {}

    /**
     * 统一拦截识别的写操作最小元数据，仅保存可信主体、路由模板与白名单目标标识，不保存请求正文或凭据。
     * @param operationId 统一业务操作标识（长度 1 至 96）
     * @param httpMethod HTTP 写操作方法（POST、PUT、PATCH、DELETE）
     * @param routePattern Spring MVC 路由模板，不含原始查询串
     * @param targetId 白名单路径标识参数，可为空
     * @param actor 服务端认证的真实操作者账号 UUID
     * @param tenant 服务端验证的当前租户 UUID；平台域写操作为空
     */
    public record WriteOperation(String operationId, String httpMethod, String routePattern,
                                 String targetId, UUID actor, UUID tenant) {}

    /**
     * 写操作请求完成时的最小审计结果。
     * @param requestKey 服务端生成的请求唯一键
     * @param traceId 32 位追踪编号
     * @param operation 已识别的写操作元数据
     * @param outcome 结果分类（COMMITTED、PERMISSION_DENIED、BUSINESS_FAILURE、EXECUTION_EXCEPTION）
     * @param reasonCode 失败公开原因码或稳定兜底码；COMMITTED 时为空
     * @param status HTTP 响应状态码（200–299 或 400–599）
     * @param elapsedMs 服务端处理耗时，毫秒，非负
     */
    public record WriteOutcome(String requestKey, String traceId, WriteOperation operation,
                               String outcome, String reasonCode, int status, long elapsedMs) {}

    private AuditRequestContext(String traceId) {
        this.traceId = traceId;
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    /** @param traceId 可信服务端请求追踪编号 @return 请求作用域，须在同一线程关闭 */
    public static AuditRequestContext open(String traceId) { return new AuditRequestContext(traceId); }

    /** @return 当前请求作用域，后台执行无请求时返回 null */
    public static AuditRequestContext current() { return CURRENT.get(); }

    /** @return 服务端生成的请求唯一键 */
    public String getRequestKey() { return requestKey; }

    /** @return 可跨服务关联的追踪编号 */
    public String getTraceId() { return traceId; }

    /** 标记有审计写入尝试。事务回滚后完成更新会匹配零行。 */
    public void markRecorded() { recorded = true; }

    /** @return 当前请求是否需回填审计耗时 */
    public boolean hasRecorded() { return recorded; }

    /**
     * 选定需要审计的关键操作。仅由已解析的统一操作门禁调用。
     * @param operation 已登记业务操作 ID
     * @param actor 服务端验证的账号
     * @param tenant 服务端验证的当前租户，平台入口为空
     */
    public void identify(String operation, UUID actor, UUID tenant) {
        boolean included = tenant == null
            ? operation.equals("Account.rolesReplace") || operation.equals("TenantMember.rolesReplaceManaged")
            : operation.equals("TenantParameter.save") || operation.equals("TenantMember.rolesReplace");
        if (included) attempt = new Attempt(operation, actor, tenant);
    }

    /**
     * 登记当前请求的写操作元数据；仅由统一操作拦截器基于服务端可信身份调用。
     * @param operationId 统一业务操作标识，符合稳定编码格式
     * @param httpMethod HTTP 写操作方法（POST、PUT、PATCH、DELETE）
     * @param routePattern Spring MVC 路由模板，长度不超过 200
     * @param targetId 白名单路径标识参数摘要，可为空
     * @param actor 服务端认证的真实操作者账号 UUID
     * @param tenant 服务端验证的当前租户 UUID；平台域写操作为空
     */
    public void recordWriteOperation(String operationId, String httpMethod, String routePattern,
                                     String targetId, UUID actor, UUID tenant) {
        if (operationId == null || !operationId.matches("[A-Za-z0-9._:@-]{1,96}")
            || httpMethod == null || !java.util.Set.of("POST", "PUT", "PATCH", "DELETE").contains(httpMethod)
            || routePattern == null || routePattern.isBlank()
            || actor == null) {
            return;
        }
        String safeRoute = routePattern.length() <= 200 ? routePattern : routePattern.substring(0, 200);
        String safeTarget = targetId != null && targetId.matches("[A-Za-z0-9._:@-]{1,128}") ? targetId : null;
        this.writeOperation = new WriteOperation(operationId, httpMethod, safeRoute, safeTarget, actor, tenant);
    }

    /** @param code 服务端已选公开错误码，只允许稳定标识；不接受正文、异常消息或请求参数 */
    public void reason(String code) {
        if ((attempt != null || writeOperation != null) && code != null && code.matches("[A-Z][A-Z0-9_]{1,95}")) {
            reasonCode = code;
        }
    }

    /**
     * @param status 最终 HTTP 状态
     * @param elapsedMs 过滤链测量的服务器响应耗时，毫秒
     * @return 已识别操作的失败摘要；成功或未识别操作返回 null
     */
    public Failure failure(int status, long elapsedMs) {
        if (attempt == null || status < 400 || status >= 600) return null;
        if (status == 401 || status == 403) {
            return failure("PERMISSION_DENIED", "HTTP_ACCESS_DENIED", status, elapsedMs);
        }
        if (status >= 500) {
            return failure("EXECUTION_EXCEPTION", "HTTP_SYSTEM_FAILURE", status, elapsedMs);
        }
        return failure("BUSINESS_FAILURE", "HTTP_REQUEST_REJECTED", status, elapsedMs);
    }

    /**
     * 计算当前写操作请求的最终审计结果；未识别写操作或非常规重定向状态返回 null。
     * @param status 最终 HTTP 状态码
     * @param elapsedMs 服务端处理耗时，毫秒，自动截断为非负值
     * @return 可持久化的写操作审计摘要，无需记录时返回 null
     */
    public WriteOutcome writeOutcome(int status, long elapsedMs) {
        if (writeOperation == null || status < 200 || (status >= 300 && status < 400) || status >= 600) {
            return null;
        }
        long safeElapsed = Math.max(0L, elapsedMs);
        if (status < 300) {
            return new WriteOutcome(requestKey, traceId, writeOperation, "COMMITTED", null, status, safeElapsed);
        }
        if (status == 401 || status == 403) {
            return new WriteOutcome(requestKey, traceId, writeOperation, "PERMISSION_DENIED",
                reasonCode == null ? "HTTP_ACCESS_DENIED" : reasonCode, status, safeElapsed);
        }
        if (status >= 500) {
            return new WriteOutcome(requestKey, traceId, writeOperation, "EXECUTION_EXCEPTION",
                reasonCode == null ? "HTTP_SYSTEM_FAILURE" : reasonCode, status, safeElapsed);
        }
        return new WriteOutcome(requestKey, traceId, writeOperation, "BUSINESS_FAILURE",
            reasonCode == null ? "HTTP_REQUEST_REJECTED" : reasonCode, status, safeElapsed);
    }

    private Failure failure(String outcome, String fallback, int status, long elapsedMs) {
        return new Failure(requestKey, traceId, attempt, outcome,
            reasonCode == null ? fallback : reasonCode, status, elapsedMs);
    }

    /** 恢复外层作用域，避免线程复用泄漏请求数据。 */
    @Override public void close() {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}
