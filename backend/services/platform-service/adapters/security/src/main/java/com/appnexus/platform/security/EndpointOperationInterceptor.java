package com.appnexus.platform.security;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.audit.AuditRequestContext;
import com.appnexus.platform.security.operation.OperationRegistry;
import org.springframework.beans.factory.ObjectProvider;

import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 平台管理与租户业务的统一操作拦截器；读取方法登记权限及服务端可信主体，并为所有写操作登记脱敏审计上下文。
 * 平台代管使用显式平台能力，目标归属、行/字段范围及事务权威校验仍由领域用例执行。
 */
public final class EndpointOperationInterceptor implements HandlerInterceptor {
    /** 纳入统一写操作审计的 HTTP 方法白名单，读请求与探测请求不写入操作审计。 */
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    /** 允许作为审计 target_id 的路径标识变量白名单，禁止采集凭据、令牌、查询串或请求体。 */
    private static final List<String> TARGET_VARIABLES = List.of(
        "id", "recordId", "record", "objectType", "type", "code", "key",
        "userId", "accountId", "roleId", "memberId", "tenantId", "tenant",
        "taskId", "instanceId", "definitionId", "processInstanceId",
        "ruleKey", "encoderKey", "menuId", "clientId", "dictionaryId",
        "unitId", "personId", "noticeId", "documentId", "templateId",
        "printerId", "jobId", "warehouseId", "productId", "categoryId"
    );

    private final AccessAuthorization authorization;
    private final ObjectProvider<OperationRegistry> operations;

    /** @param authorization 对可信请求主体进行功能准入判定
     * @param operations 提供经校验的操作定义，按请求读取元数据，授权结果不缓存
     */
    public EndpointOperationInterceptor(AccessAuthorization authorization, ObjectProvider<OperationRegistry> operations){
        this.authorization=authorization;
        this.operations=operations;
    }

    @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) throws IOException {
        if(!(handler instanceof HandlerMethod method))return true;
        String path=request.getRequestURI().substring(request.getContextPath().length());
        String declaredPermission=null;
        String operationId=null;
        String firstBindingId=null;
        for(var binding:method.getMethod().getAnnotationsByType(OperationBinding.class)){
            if(firstBindingId==null)firstBindingId=binding.id();
            if(!binding.enforceDeclaredPermission())continue;
            // 先经目录校验再读取唯一权限，避免对无效引用回退到放行。
            var definition=operations.getObject().all().stream()
                .filter(value->value.id().equals(binding.id())).findFirst().orElseThrow();
            declaredPermission=definition.permissions().getFirst();
            operationId=definition.id();
        }
        String auditOperationId = operationId != null ? operationId : firstBindingId;
        if (auditOperationId != null && WRITE_METHODS.contains(request.getMethod())) {
            captureWriteAudit(request, path, auditOperationId);
        }
        if(declaredPermission==null)return true;
        if(path.startsWith("/bff/platform/")){
            var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if(auth==null||!auth.isAuthenticated()||auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
                return reject(response,401,"AUTHENTICATION_REQUIRED");
            var actor=UUID.fromString(auth.getName());
            identifyAudit(operationId, actor, null);
            var subject=AccessAuthorization.Subject.platform(actor);
            // 平台代管必须显式登记平台能力；目标租户/成员/角色归属继续由用例复核。
            if(!authorization.hasPermission(subject,declaredPermission)){
                // 前置操作门禁沿用各管理入口的既有拒绝契约，避免鉴权提前执行改变调用方错误处理。
                String code=switch(method.getBeanType().getSimpleName()) {
                    case "AuthorizationManagementController", "PolicyTemplateController" -> "AUTHORIZATION_MANAGEMENT_DENIED";
                    case "RoleManagementController" -> "ROLE_MANAGEMENT_DENIED";
                    default -> "PLATFORM_DENIED";
                };
                return reject(response,403,code);
            }
            return true;
        }
        if(!path.startsWith("/api/"))return true;
        var value=request.getAttribute(TenantExecutionFilter.ATTRIBUTE);
        if(!(value instanceof VerifiedTenantContext context))return reject(response,409,"TENANT_REQUIRED");
        identifyAudit(operationId, context.accountId(), context.tenantId());
        var subject=AccessAuthorization.Subject.tenant(context.accountId(),context.tenantId(),context.memberId());
        if(!authorization.hasPermission(subject,declaredPermission))return reject(response,403,declaredPermission.equals("organization.permission:grant")?"GRANT_DENIED":"OPERATION_NOT_AUTHORIZED");
        return true;
    }

    /**
     * 基于服务端可信身份登记写操作审计上下文；租户接口无有效可信租户上下文时不落入平台域。
     * @param request 当前 HTTP 请求，仅读取路由模板与白名单路径标识变量
     * @param path 去掉上下文前缀后的请求路径
     * @param operationId 控制器方法绑定的稳定操作标识
     */
    private void captureWriteAudit(HttpServletRequest request, String path, String operationId) {
        var audit = AuditRequestContext.current();
        if (audit == null) return;
        UUID actor;
        UUID tenant;
        if (path.startsWith("/bff/platform/")) {
            var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()
                || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
                return;
            }
            actor = parseUuid(auth.getName());
            if (actor == null) return;
            tenant = null;
        } else if (path.startsWith("/api/")) {
            var value = request.getAttribute(TenantExecutionFilter.ATTRIBUTE);
            if (!(value instanceof VerifiedTenantContext context)) {
                return;
            }
            actor = context.accountId();
            tenant = context.tenantId();
        } else {
            return;
        }
        Object patternAttr = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String routePattern = patternAttr instanceof String pattern && !pattern.isBlank() ? pattern : path;
        audit.recordWriteOperation(operationId, request.getMethod(), routePattern,
            extractTarget(request), actor, tenant);
    }

    /** 仅从 Spring MVC 路由变量白名单提取稳定标识，禁止读取查询参数或正文。 */
    private static String extractTarget(HttpServletRequest request) {
        Object raw = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(raw instanceof Map<?, ?> variables) || variables.isEmpty()) return null;
        for (String name : TARGET_VARIABLES) {
            Object candidate = variables.get(name);
            if (candidate instanceof String text && text.matches("[A-Za-z0-9._:@-]{1,128}")) {
                return text;
            }
        }
        return null;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.length() != 36) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private void identifyAudit(String operationId, UUID actor, UUID tenant) {
        var audit = AuditRequestContext.current();
        if (audit != null) audit.identify(operationId, actor, tenant);
    }

    /** 错误响应只返回稳定码，不暴露角色、权限来源或其他租户对象。 */
    private boolean reject(HttpServletResponse response,int status,String code) throws IOException {
        var audit = AuditRequestContext.current();
        if (audit != null) audit.reason(code);
        SecurityProblem.write(response,status,code);return false;
    }
}
