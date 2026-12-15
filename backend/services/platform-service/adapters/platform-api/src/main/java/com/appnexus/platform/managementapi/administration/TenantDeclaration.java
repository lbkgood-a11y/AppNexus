package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.platform.tenant.PlatformAdministration;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台租户档案的唯一声明；租户开通与字典、地理数据初始化仍由原事务执行。 */
@Component
public final class TenantDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<String,ObjectFieldModel.Field>();
        String tenant="platform_tenant.", creation="platform_tenant_creation.";
        fields.put("id",new ObjectFieldModel.Field("UUID",tenant+"id，平台服务生成的租户标识"));
        fields.put("name",new ObjectFieldModel.Field("TEXT",tenant+"name，创建或修改请求"));
        fields.put("enabled",new ObjectFieldModel.Field("BOOLEAN",tenant+"enabled，创建启用，状态操作修改"));
        fields.put("creation.id",new ObjectFieldModel.Field("LONG",creation+"id，数据库自增记录标识"));
        fields.put("requestId",new ObjectFieldModel.Field("UUID",creation+"request_id，创建请求 UUID，用于幂等"));
        fields.put("creation.tenantId",new ObjectFieldModel.Field("UUID",creation+"tenant_id，已建立的租户"));
        fields.put("creation.actorId",new ObjectFieldModel.Field("UUID",creation+"actor_account_id，可信平台操作者"));
        fields.put("administratorAccountId",new ObjectFieldModel.Field("UUID",creation+"administrator_account_id，校验后建立成员的首位管理员"));
        fields.put("creation.name",new ObjectFieldModel.Field("TEXT",creation+"tenant_name，创建意图中的初始名称"));
        for(var owner:Map.of("audit.",tenant,"creation.",creation).entrySet()){
            for(String action:List.of("created","updated")){
                fields.put(owner.getKey()+action+"By",new ObjectFieldModel.Field("UUID",owner.getValue()+action+"_by，可信审计账号"));
                fields.put(owner.getKey()+action+"At",new ObjectFieldModel.Field("TIMESTAMP",owner.getValue()+action+"_at，数据库 UTC 时间"));
            }
        }
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT",tenant+"created_by，审计账号名称解析"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT",tenant+"updated_by，审计账号名称解析"));
        var result=Set.of("id","name","enabled");
        var list=new java.util.HashSet<>(result);fields.keySet().stream().filter(k->k.startsWith("audit.")).forEach(list::add);
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(list,Set.of()),
                "create",new ObjectFieldModel.Access(result,Set.of("requestId","name","administratorAccountId")),
                "update",new ObjectFieldModel.Access(result,Set.of("name")),"setEnabled",new ObjectFieldModel.Access(Set.of(),Set.of("enabled"))));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

    private static final String PAGE = "platform/tenants";
    private static final String API = "/bff/platform/tenants";

    /** @return 平台租户档案与四个已有专用操作的契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("PLATFORM", List.of(new DataResource(
                PlatformAdministration.TENANT_RESOURCE, "", "租户档案", "Tenants", List.of())), Map.of());
        return new Descriptor("Tenant", "租户", "Tenant", "tenant", 1, Category.SYSTEM, List.of(), List.of(
                operation("list", "查看租户", "Read tenants", "tenant:read", "GET", API),
                operation("create", "新增租户", "Create tenant", "tenant:create", "POST", API),
                operation("update", "修改租户", "Update tenant", "tenant:update", "PUT", API + "/{id}"),
                operation("setEnabled", "启停租户", "Enable or disable tenant", "tenant:enable", "PUT", API + "/{id}/state")), access);
    }

    private Operation operation(String code, String nameZh, String nameEn, String permission, String method, String api) {
        String id = "Tenant." + code;
        var page = new PageOperation(PAGE, "/" + PAGE, nameZh, nameEn, method, api);
        var interaction = new InteractionContract(id, 1, "Tenant", code, nameZh, nameEn,
                InteractionContract.Trigger.USER_ACTION, List.of());
        return new Operation(code, nameZh, nameEn, permission, id, page, List.of(), interaction);
    }
}
