package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 租户参数专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class TenantParameterDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var result=Set.of("key","value","defaultValue","description","version");
        var list=new java.util.HashSet<>(result);
        list.addAll(Set.of("audit.createdBy","audit.createdAt","audit.updatedBy","audit.updatedAt","audit.createdByName","audit.updatedByName"));
        return new ObjectFieldModel(Map.ofEntries(
            field("id","LONG","tenant_parameter.id，数据库自增主键"),
            field("tenantId","UUID","tenant_parameter.tenant_id，已认证租户"),
            field("key","TEXT","tenant_parameter.parameter_key，平台受控参数目录中的稳定键"),
            field("value","TEXT","tenant_parameter.parameter_value，当前租户保存的值，未覆盖时取定义默认值"),
            field("version","INTEGER","tenant_parameter.version，并发版本，未配置时为 -1"),
            field("audit.createdBy","UUID","tenant_parameter.created_by，可信创建账号"),
            field("audit.createdAt","TIMESTAMP","tenant_parameter.created_at，数据库 UTC 时间"),
            field("audit.updatedBy","UUID","tenant_parameter.updated_by，可信修改账号"),
            field("audit.updatedAt","TIMESTAMP","tenant_parameter.updated_at，数据库 UTC 时间"),
            field("audit.createdByName","TEXT","tenant_parameter.created_by，审计投影解析账号名称"),
            field("audit.updatedByName","TEXT","tenant_parameter.updated_by，审计投影解析账号名称"),
            field("history.id","LONG","tenant_parameter_audit.id，数据库自增主键"),
            field("history.tenantId","UUID","tenant_parameter_audit.tenant_id，当前租户"),
            field("history.actorId","UUID","tenant_parameter_audit.actor_id，可信操作者"),
            field("history.key","TEXT","tenant_parameter_audit.parameter_key，本次保存的受控参数"),
            field("history.version","INTEGER","tenant_parameter_audit.version，写入后的版本"),
            field("history.occurredAt","TIMESTAMP","tenant_parameter_audit.occurred_at，数据库事件发生时间"),
            field("history.traceId","TEXT","tenant_parameter_audit.trace_id，服务端追踪上下文"),
            field("history.requestKey","UUID","tenant_parameter_audit.request_key，服务端请求键"),
            field("history.responseTimeMs","LONG","tenant_parameter_audit.response_time_ms，服务端处理耗时，毫秒"),
            field("history.responseStatus","INTEGER","tenant_parameter_audit.response_status，实际 HTTP 状态"),
            field("history.createdBy","UUID","tenant_parameter_audit.created_by，可信创建账号"),
            field("history.createdAt","TIMESTAMP","tenant_parameter_audit.created_at，数据库 UTC 时间"),
            field("history.updatedBy","UUID","tenant_parameter_audit.updated_by，可信更新账号"),
            field("history.updatedAt","TIMESTAMP","tenant_parameter_audit.updated_at，数据库 UTC 时间"),
            field("defaultValue","TEXT","租户参数用例的固定定义，缺省有效值"),
            field("description","TEXT","租户参数用例的固定定义，参数用途说明")),Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"save",new ObjectFieldModel.Access(result,Set.of("value","version"))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("configuration.parameter", "", "租户参数", "Tenant parameters", List.of())), Map.of());
        return new Descriptor("TenantParameter", "租户参数", "Tenant Parameter", "configuration", 2, Category.CONFIGURATION, List.of(), List.of(
                operation("TenantParameter", "save", "租户参数：保存", "Save tenant parameter", "configuration.parameter:save",
                        new PageOperation("configuration/parameters", "/configuration/parameters", "租户参数：保存", "Save tenant parameter", "PUT", "/api/configuration/parameters/{key}")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("TenantParameter", "list", "读取租户参数", "Read tenant parameters", "")), access);
    }
}
