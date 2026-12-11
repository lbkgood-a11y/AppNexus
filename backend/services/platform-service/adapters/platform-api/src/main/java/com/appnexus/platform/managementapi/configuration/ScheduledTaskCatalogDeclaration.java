package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 平台任务目录唯一对象声明，租户计划仍由原对象负责。 */
@Component
public final class ScheduledTaskCatalogDeclaration implements Provider {
    /** 平台任务目录及租户开放明细的完整字段；开放不改变租户自己的任务计划。 */
    private static final Set<String> DRAFT = Set.of("draft.code","draft.nameZh","draft.nameEn","draft.targetKey");
    private static final Set<String> ENTRY = Set.of("id","draft.code","draft.nameZh","draft.nameEn","draft.targetKey","enabled","revision");
    private static final ObjectFieldModel MODEL = model();

    private static ObjectFieldModel model() {
        Set<String> list = new java.util.HashSet<>(ENTRY);
        list.addAll(Set.of("audit.createdAt","audit.createdBy","audit.updatedAt","audit.updatedBy","audit.createdByName","audit.updatedByName"));
        return new ObjectFieldModel(Map.ofEntries(
            entry("id","UUID","scheduled_task_catalog.id","平台目录条目 UUID"),
            entry("draft.code","TEXT","scheduled_task_catalog.code","目录稳定编码，发布后保持不变"),
            entry("draft.nameZh","TEXT","scheduled_task_catalog.name_zh","租户可见中文名称"),
            entry("draft.nameEn","TEXT","scheduled_task_catalog.name_en","租户可见英文名称"),
            entry("draft.targetKey","TEXT","scheduled_task_catalog.target_key","应用已注册且有执行器的目标标识"),
            entry("targetVersion","INTEGER","scheduled_task_catalog.target_version","已注册目标契约版本，最小值 1"),
            entry("defaultParameters","JSON","scheduled_task_catalog.default_parameters","与目标契约匹配的默认参数对象，禁止保存凭据"),
            entry("enabled","BOOLEAN","scheduled_task_catalog.enabled","是否允许租户选择及执行，创建时默认关闭"),
            entry("revision","LONG","scheduled_task_catalog.revision","平台配置的并发修订号，创建时为 1"),
            entry("audit.createdBy","UUID","scheduled_task_catalog.created_by","可信创建账号，系统迁移时可为空"),
            entry("audit.createdAt","TIMESTAMP","scheduled_task_catalog.created_at","数据库生成的创建 UTC 时间"),
            entry("audit.updatedBy","UUID","scheduled_task_catalog.updated_by","可信修改账号，系统迁移时可为空"),
            entry("audit.updatedAt","TIMESTAMP","scheduled_task_catalog.updated_at","数据库生成的最近修改 UTC 时间"),
            entry("opening.id","UUID","scheduled_task_catalog_tenant.id","目录与租户开放关系 UUID"),
            entry("opening.catalogId","UUID","scheduled_task_catalog_tenant.catalog_id","平台任务目录条目 UUID"),
            entry("opening.tenantId","UUID","scheduled_task_catalog_tenant.tenant_id","获准选择该目录项的租户 UUID"),
            entry("opening.createdBy","UUID","scheduled_task_catalog_tenant.created_by","可信创建账号，系统迁移时可为空"),
            entry("opening.createdAt","TIMESTAMP","scheduled_task_catalog_tenant.created_at","数据库生成的创建 UTC 时间"),
            entry("opening.updatedBy","UUID","scheduled_task_catalog_tenant.updated_by","可信修改账号，系统迁移时可为空"),
            entry("opening.updatedAt","TIMESTAMP","scheduled_task_catalog_tenant.updated_at","数据库生成的最近修改 UTC 时间"),
            entry("opening.open","BOOLEAN","scheduled_task_catalog_tenant.enabled","开放请求目标状态，按目录修订号写入"),
            entry("audit.createdByName","TEXT","scheduled_task_catalog.created_by","可信审计名称解析"),
            entry("audit.updatedByName","TEXT","scheduled_task_catalog.updated_by","可信审计名称解析")),
                Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"create",new ObjectFieldModel.Access(ENTRY,DRAFT),
                        "enable",new ObjectFieldModel.Access(ENTRY,Set.of("revision","enabled")),
                        "openTenants",new ObjectFieldModel.Access(Set.of("opening.tenantId"),Set.of()),
                        "setTenantOpen",new ObjectFieldModel.Access(ENTRY,Set.of("revision","opening.open"))));
    }

    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}
    private static Map.Entry<String,ObjectFieldModel.Field> entry(String key,String type,String column,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,column+"，"+source));
    }

    /** @return 平台维护及开放绑定操作与真实页面、HTTP 入口 */
    @Override
    public Descriptor descriptor() {
        return new Descriptor("ScheduledTaskCatalog", "任务目录", "Task catalog", "configuration", 1,
            Category.CONFIGURATION, List.of(), List.of(
                operation("ScheduledTaskCatalog", "list", "查看任务目录", "View task catalog", "platform.scheduledcatalog:read",
                    page("查看任务目录", "View task catalog", "GET", "")),
                operation("ScheduledTaskCatalog", "create", "创建目录项", "Create catalog entry", "platform.scheduledcatalog:manage",
                    page("创建目录项", "Create catalog entry", "POST", "")),
                operation("ScheduledTaskCatalog", "enable", "启停目录项", "Toggle catalog entry", "platform.scheduledcatalog:manage",
                    page("启停目录项", "Toggle catalog entry", "PUT", "/{id}/enabled")),
                operation("ScheduledTaskCatalog", "openTenants", "查看开放租户", "View open tenants", "platform.scheduledcatalog:read",
                    page("查看开放租户", "View open tenants", "GET", "/{id}/tenants")),
                operation("ScheduledTaskCatalog", "setTenantOpen", "维护租户开放", "Manage tenant access", "platform.scheduledcatalog:manage",
                    page("维护租户开放", "Manage tenant access", "PUT", "/{id}/tenants/{tenant}"))),
            new DataAccess("PLATFORM", List.of(new DataResource("platform.scheduledcatalog", "", "任务目录", "Task catalog", List.of())), Map.of()));
    }

    private static PageOperation page(String zh, String en, String method, String suffix) {
        return new PageOperation("platform/scheduled-catalog", "/platform/scheduled-catalog", zh, en, method,
            "/bff/platform/scheduled-catalog" + suffix);
    }
}
