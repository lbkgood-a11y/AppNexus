package com.appnexus.platform.managementapi.administration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.tenant.TenantInvitations;
import com.appnexus.platform.security.*;

import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 邀请管理与本人接受入口；平台写入沿用 MFA/CSRF，本人接受不要求已有租户上下文。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_CONTEXT)
public class TenantInvitationController {
    private final TenantInvitations invitations;
    public TenantInvitationController(TenantInvitations invitations){this.invitations=invitations;}
    /** 已存在账号 UUID，仅表示邀请目标，不能在接受时冒充该账号。 */
    public record Invite(UUID accountId){
        /** 在 DTO 绑定前检查原始字段，保持既有 accountId 请求格式。 */
        @com.fasterxml.jackson.annotation.JsonCreator(mode=com.fasterxml.jackson.annotation.JsonCreator.Mode.DELEGATING)
        public static Invite parse(Map<String,Object> input) {
            if(!TenantInvitationDeclaration.access("invite").accepts(input,""))throw invalid();
            return new Invite(identifier(input.get("accountId")));
        }
    }
    /** 凭证不进入 URL 或日志，仅在本人 CSRF 请求体中提交。 */
    public record Acceptance(UUID invitationId,String token){
        /** 校验原始字段；请求使用 invitationId 表示邀请主键。 */
        @com.fasterxml.jackson.annotation.JsonCreator(mode=com.fasterxml.jackson.annotation.JsonCreator.Mode.DELEGATING)
        public static Acceptance parse(Map<String,Object> input){
            var access=TenantInvitationDeclaration.access("accept");
            for(var key:input.keySet()){
                if (!("invitationId".equals(key) && access.writable().contains("id") || "token".equals(key) && access.writable().contains("token")))throw invalid();
            }
            if (!(input.get("token") instanceof String value))throw invalid();
            return new Acceptance(identifier(input.get("invitationId")),value);
        }
        @Override public String toString(){return "Acceptance[redacted]";}
    }

    private static UUID identifier(Object value) {
        if (!(value instanceof String text))throw invalid();
        try{return UUID.fromString(text);}catch(IllegalArgumentException error){throw invalid();}
    }
    private static TenantInvitations.Rejection invalid(){return new TenantInvitations.Rejection(400,"INVITATION_INVALID");}

    private Map<String,Object> view(String operation,TenantInvitations.View row) {
        Map<String,Object> values=new LinkedHashMap<>();
        values.put("id",row.id());values.put("tenantId",row.tenantId());values.put("accountId",row.accountId());
        values.put("status",row.status());values.put("expiresAt",row.expiresAt());
        return TenantInvitationDeclaration.access(operation).project(values,"");
    }
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="TenantInvitation.list", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_invitation",managedTenant="tenant")
 @GetMapping("/bff/platform/tenants/{tenant}/invitations")
    ResponseEntity<List<Map<String,Object>>> list(Authentication auth,@PathVariable UUID tenant){return ok(invitations.list(UUID.fromString(auth.getName()),tenant).stream().map(row->view("list",row)).toList());}
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="TenantInvitation.invite", reference=true, enforceDeclaredPermission=true)
  @PostMapping("/bff/platform/tenants/{tenant}/invitations")
    ResponseEntity<SensitiveResponse> invite(Authentication auth,@PathVariable UUID tenant,@RequestBody Invite input){var created=invitations.invite(UUID.fromString(auth.getName()),tenant,input.accountId());
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("invitation",view("invite",created.invitation()));
        if(TenantInvitationDeclaration.access("invite").readable().contains("token"))result.put("token",created.token());
        return ok(new SensitiveResponse(result));}
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="TenantInvitation.revoke", reference=true, enforceDeclaredPermission=true)
  @DeleteMapping("/bff/platform/tenants/{tenant}/invitations/{id}")
    ResponseEntity<Void> revoke(Authentication auth,@PathVariable UUID tenant,@PathVariable UUID id,@RequestBody(required=false) Map<String,Object> input){if(input!=null&&!TenantInvitationDeclaration.access("revoke").accepts(input,""))throw invalid();invitations.revoke(UUID.fromString(auth.getName()),tenant,id);return ResponseEntity.noContent().build();}
    /** 本人激活只创建成员身份，租户选择/业务授权仍分别执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="TenantInvitation.accept", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.SELF)
    @PostMapping("/bff/account/tenant-invitations/acceptance")
    ResponseEntity<Map<String,Object>> accept(Authentication auth,@RequestBody Acceptance input){var accepted=invitations.accept(UUID.fromString(auth.getName()),input.invitationId(),input.token());
        return ok(TenantInvitationDeclaration.access("accept").project(Map.of("tenantId",accepted.tenantId(),"memberId",accepted.memberId()),""));}
    private <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
