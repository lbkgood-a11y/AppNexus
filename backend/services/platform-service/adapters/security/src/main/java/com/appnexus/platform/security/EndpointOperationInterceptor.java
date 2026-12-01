package com.appnexus.platform.security;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.audit.AuditRequestContext;
import com.appnexus.platform.security.operation.OperationRegistry;
import org.springframework.beans.factory.ObjectProvider;

import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 平台管理与租户业务的统一操作拦截器；读取方法登记权限及服务端可信主体。
 * 平台代管使用显式平台能力，目标归属、行/字段范围及事务权威校验仍由领域用例执行。
 */
public final class EndpointOperationInterceptor implements HandlerInterceptor {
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
        for(var binding:method.getMethod().getAnnotationsByType(OperationBinding.class)){
            if(!binding.enforceDeclaredPermission())continue;
            // 先经目录校验再读取唯一权限，避免对无效引用回退到放行。
            var definition=operations.getObject().all().stream()
                .filter(value->value.id().equals(binding.id())).findFirst().orElseThrow();
            declaredPermission=definition.permissions().getFirst();
            operationId=definition.id();
        }
        if(declaredPermission==null)return true;
        if(path.startsWith("/bff/platform/")){
            var auth=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if(auth==null||!auth.isAuthenticated()||auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
                return reject(response,401,"AUTHENTICATION_REQUIRED");
            var actor=java.util.UUID.fromString(auth.getName());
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
    private void identifyAudit(String operationId, java.util.UUID actor, java.util.UUID tenant) {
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
