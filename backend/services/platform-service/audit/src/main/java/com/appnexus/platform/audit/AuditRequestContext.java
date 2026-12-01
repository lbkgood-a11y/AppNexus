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
    private String reasonCode;

    /** 已识别的可信操作身份。平台代管失败归平台域，目标租户不来自 URL。 */
    public record Attempt(String operation, UUID actor, UUID tenant) {}

    /** 单个失败请求的最小审计载荷。耗时单位为毫秒，状态为 HTTP 4xx 或 5xx。 */
    public record Failure(String requestKey, String traceId, Attempt attempt, String outcome,
                          String reasonCode, int status, long elapsedMs) {}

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

    /** @param code 服务端已选公开错误码，只允许稳定标识；不接受正文、异常消息或请求参数 */
    public void reason(String code) {
        if (attempt != null && code != null && code.matches("[A-Z][A-Z0-9_]{1,95}")) reasonCode = code;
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
