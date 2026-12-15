package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 租户邀请专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class TenantInvitationDeclaration implements Provider {
    private static final ObjectFieldModel MODEL = model();

    private static ObjectFieldModel model() {
        var view=Set.of("id","tenantId","accountId","status","expiresAt");
        var list=new java.util.HashSet<>(view);
        list.addAll(Set.of("audit.createdBy","audit.updatedBy","audit.createdAt","audit.updatedAt","audit.createdByName","audit.updatedByName"));
        var invite=new java.util.HashSet<>(view);invite.add("token");
        return new ObjectFieldModel(Map.ofEntries(
                field("id","UUID","tenant_invitation.id，服务端生成；接受时 invitationId 用于定位"),
                field("tenantId","UUID","tenant_invitation.tenant_id，平台授权后的目标租户，接受时从邀请重读"),
                field("accountId","UUID","tenant_invitation.account_id，经校验的受邀账号"),
                field("status","TEXT","tenant_invitation.status，服务端状态机"),
                field("expiresAt","TIMESTAMP","tenant_invitation.expires_at，服务端计算到期时刻"),
                field("tokenHash","BINARY","tenant_invitation.token_hash，随机邀请凭证的 SHA-256 摘要"),
                field("invitedBy","UUID","tenant_invitation.invited_by，可信邀请人"),
                field("audit.createdBy","UUID","tenant_invitation.created_by，可信审计账号"),
                field("audit.updatedBy","UUID","tenant_invitation.updated_by，可信审计账号"),
                field("audit.createdAt","TIMESTAMP","tenant_invitation.created_at，数据库 UTC 时间"),
                field("audit.updatedAt","TIMESTAMP","tenant_invitation.updated_at，数据库 UTC 时间"),
                field("audit.createdByName","TEXT","tenant_invitation.created_by，经统一审计名称解析"),
                field("audit.updatedByName","TEXT","tenant_invitation.updated_by，经统一审计名称解析"),
                field("memberId","UUID","tenant_member.id，接受邀请时由用例建立或复用"),
                field("token","TEXT","InvitationService.invite 生成的一次性凭证；本人接受时提交，原文不落表")),
                Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"invite",new ObjectFieldModel.Access(invite,Set.of("accountId")),
                        "accept",new ObjectFieldModel.Access(Set.of("tenantId","memberId"),Set.of("id","token")),
                        "revoke",new ObjectFieldModel.Access(Set.of(),Set.of())));
    }

    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source) {
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("PLATFORM", List.of(
                new DataResource("tenant.invitation", "", "租户邀请", "Tenant invitations", List.of(
                        new DataField("accountId", "受邀账号", "Invited account", "IDENTIFIER", Set.of("HIDDEN"))))), Map.of());
        return new Descriptor("TenantInvitation", "租户邀请", "Tenant Invitation", "tenant", 3, Category.SYSTEM, List.of(), List.of(
                operation("TenantInvitation", "list", "租户邀请：查看列表", "Read invitations", "tenant.invitation:read",
                        new PageOperation("platform/tenants", "/platform/tenants", "租户邀请：查看列表", "Read invitations", "GET", "/bff/platform/tenants/{tenant}/invitations")),
                operation("TenantInvitation", "invite", "租户邀请：发送邀请", "Invite tenant members", "tenant.invitation:create",
                        new PageOperation("platform/tenants", "/platform/tenants", "租户邀请：发送邀请", "Invite tenant members", "POST", "/bff/platform/tenants/{tenant}/invitations")),
                operation("TenantInvitation", "revoke", "租户邀请：撤销", "Revoke invitations", "tenant.invitation:revoke",
                        new PageOperation("platform/tenants", "/platform/tenants", "租户邀请：撤销", "Revoke invitations", "DELETE", "/bff/platform/tenants/{tenant}/invitations/{id}")),
                operation("TenantInvitation", "accept", "租户邀请：接受邀请", "Accept tenant invitation", "",
                        new PageOperation("account/profile", "/account/profile", "租户邀请：接受邀请", "Accept tenant invitation", "POST", "/bff/account/tenant-invitations/acceptance"))), access);
    }
}
