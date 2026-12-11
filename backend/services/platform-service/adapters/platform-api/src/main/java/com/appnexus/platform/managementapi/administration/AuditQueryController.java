package com.appnexus.platform.managementapi.administration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.audit.AuditQueries;
import com.appnexus.platform.security.*;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 平台及租户审计入口；普通租户调用方不能使用平台可选 tenantId 扩大读取范围。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.AUTHORIZATION_MANAGEMENT)
public class AuditQueryController {
    private final AuditQueries audit;
    public AuditQueryController(AuditQueries audit){this.audit=audit;}
    /** 平台管理员审计，tenantId 缺省仅平台操作；分页缺省 1/20，最大 100 条。 */
     @com.appnexus.contracts.operation.OperationBinding(id="AuditEvent.platformList", reference=true, enforceDeclaredPermission=true)
    @com.appnexus.contracts.operation.RecordAuditNames(paths={"items"},platform=true,event=true)
    @GetMapping("/bff/platform/audits")
    ResponseEntity<AuditQueries.Page> platform(Authentication auth,@RequestParam(required=false) UUID tenantId,
        @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,
        @RequestParam(required=false) String traceId,@RequestParam(required=false) Instant from,
        @RequestParam(required=false) Instant until,@RequestParam(required=false) String eventActor,
        @RequestParam(required=false) String action,@RequestParam(required=false) String outcome) {
        return ok(audit.platformSearch(UUID.fromString(auth.getName()),tenantId,page,pageSize,
            new AuditQueries.Criteria(traceId,from,until,eventActor,action,outcome)));
    }
    /** 当前租户审计，租户仅从统一上下文取得；忽略任何客户端 tenantId 选择意图。 */

 @com.appnexus.contracts.operation.OperationBinding(id="AuditEvent.list", reference=true, enforceDeclaredPermission=true)
 @com.appnexus.contracts.operation.RecordAuditNames(paths={"items"},event=true)
  @GetMapping("/api/audits")
    ResponseEntity<AuditQueries.Page> tenant(HttpServletRequest request,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,@RequestParam(required=false) String traceId){
        if(!(request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context))throw AccountSettingsController.problem(HttpStatus.CONFLICT,"TENANT_REQUIRED","请选择有效租户");
        return ok(audit.tenant(context,page,pageSize,traceId));
    }
    private <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
