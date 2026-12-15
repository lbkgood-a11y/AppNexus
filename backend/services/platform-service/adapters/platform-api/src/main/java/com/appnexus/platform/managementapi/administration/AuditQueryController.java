package com.appnexus.platform.managementapi.administration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.audit.AuditQueries;
import com.appnexus.platform.security.*;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 平台及租户审计入口；普通租户调用方不能使用平台可选 tenantId 扩大读取范围。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.AUTHORIZATION_MANAGEMENT)
public class AuditQueryController {
    private final AuditQueries audit;
    private final JsonMapper json;
    /** @param audit 按平台或租户准入读取摘要的用例 @param json 实际 HTTP 序列化映射器 */
    public AuditQueryController(AuditQueries audit,JsonMapper json){this.audit=audit;this.json=json;}
    /** 平台管理员审计，tenantId 缺省仅平台操作；分页缺省 1/20，最大 100 条。 */
     @com.appnexus.contracts.operation.OperationBinding(id="AuditEvent.platformList", reference=true, enforceDeclaredPermission=true)
    @com.appnexus.contracts.operation.RecordAuditNames(paths={"items"},platform=true,event=true)
    @GetMapping("/bff/platform/audits")
    ResponseEntity<Map<String,Object>> platform(Authentication auth,@RequestParam(required=false) UUID tenantId,
        @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,
        @RequestParam(required=false) String traceId,@RequestParam(required=false) Instant from,
        @RequestParam(required=false) Instant until,@RequestParam(required=false) String eventActor,
        @RequestParam(required=false) String action,@RequestParam(required=false) String outcome,@RequestBody(required=false) Map<String,Object> fields) {
        requireNoWrites("platformList",fields);
        return ok("platformList",audit.platformSearch(UUID.fromString(auth.getName()),tenantId,page,pageSize,
            new AuditQueries.Criteria(traceId,from,until,eventActor,action,outcome)));
    }
    /** 当前租户审计，租户仅从统一上下文取得；忽略任何客户端 tenantId 选择意图。 */

 @com.appnexus.contracts.operation.OperationBinding(id="AuditEvent.list", reference=true, enforceDeclaredPermission=true)
 @com.appnexus.contracts.operation.RecordAuditNames(paths={"items"},event=true)
  @GetMapping("/api/audits")
    ResponseEntity<Map<String,Object>> tenant(HttpServletRequest request,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,@RequestParam(required=false) String traceId,@RequestBody(required=false) Map<String,Object> fields){
        if(!(request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context))throw AccountSettingsController.problem(HttpStatus.CONFLICT,"TENANT_REQUIRED","请选择有效租户");
        requireNoWrites("list",fields);
        return ok("list",audit.tenant(context,page,pageSize,traceId));
    }
    private void requireNoWrites(String operation,Map<String,Object> fields){
        if(fields!=null&&!AuditEventDeclaration.access(operation).accepts(fields,""))
            throw AccountSettingsController.problem(HttpStatus.BAD_REQUEST,"INVALID_AUDIT_QUERY","审计查询不接受写入字段");
    }
    private ResponseEntity<Map<String,Object>> ok(String operation,AuditQueries.Page page){
        var result=AuditEventDeclaration.access(operation).project(json.convertValue(page,Map.class),"");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
