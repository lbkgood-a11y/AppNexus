package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.platform.security.IntegrationClients;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台集成客户端的唯一声明；机器身份的令牌能力仍由 OAuth 安全链执行。 */
@Component
public final class IntegrationClientDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("id","TEXT","integration_client.id，业务端口持久化记录"),
                field("tenantId","UUID","integration_client.tenant_id，可信租户归属"),
                field("name","TEXT","integration_client.name，业务端口持久化记录"),
                field("enabled","BOOLEAN","integration_client.enabled，业务端口持久化记录"),
                field("version","INTEGER","integration_client.authority_version，业务端口持久化记录"),
                field("audit.createdAt","TIMESTAMP","integration_client.created_at，数据库 UTC 创建时间"),
                field("previousSecretHash","TEXT","integration_client.previous_secret_hash，业务端口持久化记录"),
                field("previousSecretUntil","TIMESTAMP","integration_client.previous_secret_until，业务端口持久化记录"),
                field("audit.createdBy","UUID","integration_client.created_by，可信创建账号，历史未知保留空值"),
                field("audit.updatedBy","UUID","integration_client.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","integration_client.updated_at，数据库 UTC 修改时间"),
                field("change.id","LONG","integration_client_audit.id，业务端口持久化记录"),
                field("change.actorId","UUID","integration_client_audit.actor_id，业务端口持久化记录"),
                field("change.clientId","TEXT","integration_client_audit.client_id，业务端口持久化记录"),
                field("change.action","TEXT","integration_client_audit.action，业务端口持久化记录"),
                field("change.occurredAt","TIMESTAMP","integration_client_audit.occurred_at，业务端口持久化记录"),
                field("change.audit.createdBy","UUID","integration_client_audit.created_by，可信创建账号，历史未知保留空值"),
                field("change.audit.createdAt","TIMESTAMP","integration_client_audit.created_at，数据库 UTC 创建时间"),
                field("change.audit.updatedBy","UUID","integration_client_audit.updated_by，可信修改账号，历史未知保留空值"),
                field("change.audit.updatedAt","TIMESTAMP","integration_client_audit.updated_at，数据库 UTC 修改时间"),
                field("change.tenantId","UUID","integration_client_audit.tenant_id，可信租户归属"),
                field("registration.id","TEXT","oauth2_registered_client.id，业务端口持久化记录"),
                field("registration.clientId","TEXT","oauth2_registered_client.client_id，业务端口持久化记录"),
                field("registration.clientIdIssuedAt","TIMESTAMP","oauth2_registered_client.client_id_issued_at，业务端口持久化记录"),
                field("registration.clientSecret","TEXT","oauth2_registered_client.client_secret，业务端口持久化记录"),
                field("registration.clientSecretExpiresAt","TIMESTAMP","oauth2_registered_client.client_secret_expires_at，业务端口持久化记录"),
                field("registration.clientName","TEXT","oauth2_registered_client.client_name，业务端口持久化记录"),
                field("registration.clientAuthenticationMethods","TEXT","oauth2_registered_client.client_authentication_methods，业务端口持久化记录"),
                field("registration.authorizationGrantTypes","TEXT","oauth2_registered_client.authorization_grant_types，业务端口持久化记录"),
                field("registration.redirectUris","TEXT","oauth2_registered_client.redirect_uris，业务端口持久化记录"),
                field("registration.postLogoutRedirectUris","TEXT","oauth2_registered_client.post_logout_redirect_uris，业务端口持久化记录"),
                field("scopes","TEXT_LIST","oauth2_registered_client.scopes，业务端口持久化记录"),
                field("registration.clientSettings","TEXT","oauth2_registered_client.client_settings，业务端口持久化记录"),
                field("registration.tokenSettings","TEXT","oauth2_registered_client.token_settings，业务端口持久化记录")));
        fields.put("secret",new ObjectFieldModel.Field("TEXT","IntegrationClients 创建或轮换时生成的一次性随机密钥，数据库只保存哈希"));
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT","integration_client.created_by，审计账号名称解析"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT","integration_client.updated_by，审计账号名称解析"));
        var view=Set.of("id","tenantId","name","enabled","version","scopes");
        var list=new java.util.HashSet<>(view);
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var receipt=new java.util.HashSet<>(view);receipt.add("secret");
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(list,Set.of()),
                "create",new ObjectFieldModel.Access(receipt,Set.of("name","scopes")),
                "update",new ObjectFieldModel.Access(view,Set.of("version","enabled","scopes")),
                "rotate",new ObjectFieldModel.Access(receipt,Set.of("version"))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

    private static final String TENANT_CLIENTS = "/bff/platform/tenants/{tenant}/clients";
    private static final String CLIENT = "/bff/platform/clients/{id}";

    /** @return 专用管理操作及平台资源；密钥和令牌不属于通用数据投影 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("PLATFORM", List.of(new DataResource(
                IntegrationClients.RESOURCE, "", "集成客户端", "Integration clients", List.of())), Map.of());
        return new Descriptor("IntegrationClient", "集成客户端", "Integration Client", "identity", 1,
                Category.SYSTEM, List.of(), List.of(
                        operation("list", "查看集成客户端", "Read integration clients",
                                "integration.client:read", "GET", TENANT_CLIENTS),
                        operation("create", "新增集成客户端", "Create integration clients",
                                "integration.client:create", "POST", TENANT_CLIENTS),
                        operation("update", "修改集成客户端", "Update integration clients",
                                "integration.client:update", "PUT", CLIENT),
                        operation("rotate", "轮换客户端密钥", "Rotate integration secrets",
                                "integration.client:rotate_secret", "POST", CLIENT + "/secret-rotation")), access);
    }

    private Operation operation(String code, String nameZh, String nameEn, String permission, String method, String api) {
        String id = "IntegrationClient." + code;
        var page = new PageOperation("platform/tenants", "/platform/tenants", nameZh, nameEn, method, api);
        var interaction = new InteractionContract(id, 1, "IntegrationClient", code, nameZh, nameEn,
                InteractionContract.Trigger.USER_ACTION, List.of());
        return new Operation(code, nameZh, nameEn, permission, id, page, List.of(), interaction);
    }
}
