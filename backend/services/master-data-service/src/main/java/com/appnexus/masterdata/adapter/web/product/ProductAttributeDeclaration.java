package com.appnexus.masterdata.adapter.web.product;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 商品属性专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
public final class ProductAttributeDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        Map<String,ObjectFieldModel.Field> fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("history.tenantId","UUID","md_master_status_change.tenant_id，可信租户归属"),
                field("history.objectType","TEXT","md_master_status_change.object_type，业务对象或其子资源的固定编码"),
                field("history.objectId","UUID","md_master_status_change.object_id，发生启停的主数据记录 UUID"),
                field("history.version","LONG","md_master_status_change.to_version，成功启停后产生的记录版本"),
                field("history.beforeEnabled","BOOLEAN","md_master_status_change.before_enabled，变更前启用状态"),
                field("history.afterEnabled","BOOLEAN","md_master_status_change.after_enabled，变更后启用状态"),
                field("history.createdBy","UUID","md_master_status_change.created_by，可信创建账号，历史未知保留空值"),
                field("history.createdAt","TIMESTAMP","md_master_status_change.created_at，数据库 UTC 创建时间"),
                field("history.audit.updatedBy","UUID","md_master_status_change.updated_by，可信修改账号，历史未知保留空值"),
                field("history.audit.updatedAt","TIMESTAMP","md_master_status_change.updated_at，数据库 UTC 修改时间"),
                field("history.id","LONG","md_master_status_change.id，数据库生成的记录主键"),
                field("id","UUID","md_product_attribute.id，稳定属性UUID"),
                field("tenantId","UUID","md_product_attribute.tenant_id，可信租户归属"),
                field("code","TEXT","md_product_attribute.code，稳定属性编码，创建后不可改"),
                field("groupId","UUID","md_product_attribute.group_id，同租户属性分组，可为空"),
                field("enabled","BOOLEAN","md_product_attribute.enabled，默认启用"),
                field("version","LONG","md_product_attribute.version，乐观锁版本"),
                field("audit.createdBy","UUID","md_product_attribute.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_product_attribute.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_product_attribute.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_product_attribute.updated_at，数据库 UTC 修改时间"),
                field("group.id","UUID","md_product_attribute_group.id，属性分组UUID"),
                field("group.tenantId","UUID","md_product_attribute_group.tenant_id，可信租户归属"),
                field("group.code","TEXT","md_product_attribute_group.code，租户内唯一分组编码，创建后不改"),
                field("group.name","TEXT","md_product_attribute_group.name，分组名称，必填"),
                field("group.enabled","BOOLEAN","md_product_attribute_group.enabled，默认启用"),
                field("group.version","LONG","md_product_attribute_group.version，乐观锁版本"),
                field("group.audit.createdBy","UUID","md_product_attribute_group.created_by，可信创建账号，历史未知保留空值"),
                field("group.audit.createdAt","TIMESTAMP","md_product_attribute_group.created_at，数据库 UTC 创建时间"),
                field("group.audit.updatedBy","UUID","md_product_attribute_group.updated_by，可信修改账号，历史未知保留空值"),
                field("group.audit.updatedAt","TIMESTAMP","md_product_attribute_group.updated_at，数据库 UTC 修改时间"),
                field("revision.options.id","UUID","md_product_attribute_option.id，枚举选项UUID"),
                field("revision.options.tenantId","UUID","md_product_attribute_option.tenant_id，可信租户归属"),
                field("revision.options.revisionId","UUID","md_product_attribute_option.revision_id，属性修订UUID"),
                field("revision.options.code","TEXT","md_product_attribute_option.option_code，修订内稳定选项编码"),
                field("revision.options.label","TEXT","md_product_attribute_option.label，选项显示名称快照"),
                field("revision.options.sortOrder","INTEGER","md_product_attribute_option.sort_order，显示顺序，默认0"),
                field("revision.options.enabled","BOOLEAN","md_product_attribute_option.enabled，默认启用，历史选项不物理删除"),
                field("revision.options.audit.createdBy","UUID","md_product_attribute_option.created_by，可信创建账号，历史未知保留空值"),
                field("revision.options.audit.createdAt","TIMESTAMP","md_product_attribute_option.created_at，数据库 UTC 创建时间"),
                field("revision.options.audit.updatedBy","UUID","md_product_attribute_option.updated_by，可信修改账号，历史未知保留空值"),
                field("revision.options.audit.updatedAt","TIMESTAMP","md_product_attribute_option.updated_at，数据库 UTC 修改时间"),
                field("revision.id","UUID","md_product_attribute_revision.id，属性修订UUID"),
                field("revision.tenantId","UUID","md_product_attribute_revision.tenant_id，可信租户归属"),
                field("revision.attributeId","UUID","md_product_attribute_revision.attribute_id，稳定属性UUID"),
                field("revision.revision","LONG","md_product_attribute_revision.revision_no，同属性修订号，从1递增"),
                field("revision.name","TEXT","md_product_attribute_revision.name，发布时属性名称快照"),
                field("revision.dataType","TEXT","md_product_attribute_revision.data_type，TEXT/INTEGER/DECIMAL/BOOLEAN/SINGLE_SELECT/MULTI_SELECT/DATE"),
                field("revision.unitId","UUID","md_product_attribute_revision.unit_id，数值属性单位UUID；非数值必须为空"),
                field("revision.numericScale","INTEGER","md_product_attribute_revision.numeric_scale，数值小数位0至12；非数值为空"),
                field("revision.validationJson","JSON","md_product_attribute_revision.validation_json，有限声明式校验规则；不允许SQL或脚本"),
                field("revision.state","TEXT","md_product_attribute_revision.state，DRAFT/PUBLISHED/RETIRED"),
                field("revision.publishedAt","TIMESTAMP","md_product_attribute_revision.published_at，发布UTC时间；草稿为空"),
                field("revision.createdBy","UUID","md_product_attribute_revision.created_by，可信创建账号，历史未知保留空值"),
                field("revision.createdAt","TIMESTAMP","md_product_attribute_revision.created_at，数据库 UTC 创建时间"),
                field("revision.updatedBy","UUID","md_product_attribute_revision.updated_by，可信修改账号，历史未知保留空值"),
                field("revision.updatedAt","TIMESTAMP","md_product_attribute_revision.updated_at，数据库 UTC 修改时间")));
        fields.put("history.createdByName",new ObjectFieldModel.Field("TEXT","md_master_status_change.created_by，按授权解析账号显示名称"));
        var history=new ObjectFieldModel.Access(Set.of("history.version","history.beforeEnabled","history.afterEnabled","history.createdBy","history.createdByName","history.createdAt"),Set.of());
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT","由创建账号授权解析姓名"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT","由修改账号授权解析姓名"));
        fields.put("group.audit.createdByName",new ObjectFieldModel.Field("TEXT","由创建账号授权解析姓名"));
        fields.put("group.audit.updatedByName",new ObjectFieldModel.Field("TEXT","由修改账号授权解析姓名"));
        fields.put("name",new ObjectFieldModel.Field("TEXT","md_product_attribute_revision.name，按发布状态和最新版本解析的属性摘要"));
        fields.put("dataType",new ObjectFieldModel.Field("TEXT","md_product_attribute_revision.data_type，按发布状态和最新版本解析的属性摘要"));
        fields.put("revision.version",new ObjectFieldModel.Field("LONG","修订请求中的父属性 CAS 版本，初始修订由新建事务产生"));
        fields.put("ok",new ObjectFieldModel.Field("BOOLEAN","属性修订发布用例成功回执"));
        var draft=Set.of("revision.name","revision.dataType","revision.unitId","revision.numericScale","revision.validationJson","revision.version","revision.options.code","revision.options.label");
        var create=new java.util.HashSet<>(draft);create.addAll(Set.of("code","groupId","version"));
        var attribute=new java.util.HashSet<>(Set.of("id","code","groupId","enabled","version","name","dataType"));
        var group=new java.util.HashSet<>(Set.of("group.id","group.code","group.name","group.enabled","group.version"));
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(attribute::add);
        fields.keySet().stream().filter(key->key.startsWith("group.audit.")).forEach(group::add);
        var groupInput=Set.of("group.code","group.name","group.version");
        return new ObjectFieldModel(fields,Map.ofEntries(
                Map.entry("list",new ObjectFieldModel.Access(attribute,Set.of())),Map.entry("listGroups",new ObjectFieldModel.Access(group,Set.of())),
                Map.entry("create",new ObjectFieldModel.Access(Set.of("id"),create)),
                Map.entry("update",new ObjectFieldModel.Access(Set.of(),Set.of("code","groupId","version"))),
                Map.entry("createGroup",new ObjectFieldModel.Access(Set.of("group.id"),groupInput)),Map.entry("updateGroup",new ObjectFieldModel.Access(Set.of(),groupInput)),
                Map.entry("setStatus",new ObjectFieldModel.Access(Set.of(),Set.of("enabled","version"))),
                Map.entry("setGroupStatus",new ObjectFieldModel.Access(Set.of(),Set.of("group.enabled","group.version"))),
                Map.entry("readStatusHistory",history),Map.entry("readGroupStatusHistory",history),
                Map.entry("createRevision",new ObjectFieldModel.Access(Set.of("revision.id","revision.revision"),draft)),
                Map.entry("updateRevision",new ObjectFieldModel.Access(Set.of(),draft)),
                Map.entry("publishRevision",new ObjectFieldModel.Access(Set.of("ok"),Set.of("version"))),
                Map.entry("retireRevision",new ObjectFieldModel.Access(Set.of(),Set.of("version"))),
                Map.entry("readRevisions",new ObjectFieldModel.Access(Set.of("revision.id","revision.attributeId","revision.revision","revision.name","revision.dataType","revision.unitId","revision.numericScale","revision.validationJson","revision.state","revision.createdBy","revision.createdAt","revision.updatedBy","revision.updatedAt"),Set.of())),
                Map.entry("createOption",new ObjectFieldModel.Access(Set.of("revision.options.id"),Set.of("revision.options.code","revision.options.label","revision.options.sortOrder","version"))),
                Map.entry("readOptions",new ObjectFieldModel.Access(Set.of("revision.options.id","revision.options.code","revision.options.label","revision.options.sortOrder"),Set.of()))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("masterdata.productattribute", "", "商品属性", "Product attributes", List.of()),
                new DataResource("masterdata.productattribute.group", "masterdata.productattribute", "属性组", "Attribute groups", List.of()),
                new DataResource("masterdata.productattribute.revision", "masterdata.productattribute", "属性版本", "Attribute revisions", List.of()),
                new DataResource("masterdata.productattribute.option", "masterdata.productattribute", "属性选项", "Attribute options", List.of())), Map.of());
        return new Descriptor("ProductAttribute", "商品属性", "Product attributes", "master-data", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("ProductAttribute", "listGroups", "查询属性分组", "List attribute groups", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查询属性分组", "List attribute groups", "GET", "/api/master-data/product-attribute/groups")),
                operation("ProductAttribute", "createGroup", "新增属性分组", "Create attribute group", "masterdata.productattribute:create",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "新增属性分组", "Create attribute group", "POST", "/api/master-data/product-attribute/groups")),
                operation("ProductAttribute", "list", "查询商品属性", "List product attributes", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查询商品属性", "List product attributes", "GET", "/api/master-data/product-attribute")),
                operation("ProductAttribute", "create", "新增商品属性及初始草稿", "Create product attribute with initial draft", "masterdata.productattribute:create",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "新增商品属性及初始草稿", "Create product attribute with initial draft", "POST", "/api/master-data/product-attribute")),
                operation("ProductAttribute", "createRevision", "新增属性修订", "Create attribute revision", "masterdata.productattribute:update",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "新增属性修订", "Create attribute revision", "POST", "/api/master-data/product-attribute/{id}/revisions")),
                operation("ProductAttribute", "publishRevision", "发布属性修订", "Publish attribute revision", "masterdata.productattribute:publish",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "发布属性修订", "Publish attribute revision", "POST", "/api/master-data/product-attribute/revisions/{id}/publish")),
                operation("ProductAttribute", "createOption", "新增属性选项", "Create attribute option", "masterdata.productattribute:update",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "新增属性选项", "Create attribute option", "POST", "/api/master-data/product-attribute/revisions/{id}/options")),
                operation("ProductAttribute", "readRevisions", "查看属性修订", "Read attribute revisions", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查看属性修订", "Read attribute revisions", "GET", "/api/master-data/product-attribute/{id}/revisions")),
                operation("ProductAttribute", "readOptions", "查看属性选项", "Read attribute options", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查看属性选项", "Read attribute options", "GET", "/api/master-data/product-attribute/revisions/{id}/options")),
                operation("ProductAttribute", "updateGroup", "维护商品属性配置", "Maintain product attribute configuration", "masterdata.productattribute:update",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "维护商品属性配置", "Maintain product attribute configuration", "PUT", "/api/master-data/product-attribute/groups/{id}")),
                operation("ProductAttribute", "update", "维护商品属性配置", "Maintain product attribute configuration", "masterdata.productattribute:update",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "维护商品属性配置", "Maintain product attribute configuration", "PUT", "/api/master-data/product-attribute/{id}")),
                operation("ProductAttribute", "setGroupStatus", "维护商品属性配置", "Maintain product attribute configuration", "masterdata.productattribute:set_status",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "维护商品属性配置", "Maintain product attribute configuration", "PUT", "/api/master-data/product-attribute/groups/{id}/status")),
                operation("ProductAttribute", "readGroupStatusHistory", "查看启停历史", "Read status history", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查看启停历史", "Read status history", "GET", "/api/master-data/product-attribute/groups/{id}/status-history")),
                operation("ProductAttribute", "readStatusHistory", "查看启停历史", "Read status history", "masterdata.productattribute:read",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "查看启停历史", "Read status history", "GET", "/api/master-data/product-attribute/{id}/status-history")),
                operation("ProductAttribute", "setStatus", "维护商品属性配置", "Maintain product attribute configuration", "masterdata.productattribute:set_status",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "维护商品属性配置", "Maintain product attribute configuration", "PUT", "/api/master-data/product-attribute/{id}/status")),
                operation("ProductAttribute", "retireRevision", "退役属性修订", "Retire attribute revision", "masterdata.productattribute:publish",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "退役属性修订", "Retire attribute revision", "POST", "/api/master-data/product-attribute/revisions/{id}/retire")),
                operation("ProductAttribute", "updateRevision", "编辑属性修订草稿", "Update attribute revision draft", "masterdata.productattribute:update",
                        new PageOperation("master-data/product-attribute", "/master-data/product-attribute", "编辑属性修订草稿", "Update attribute revision draft", "PUT", "/api/master-data/product-attribute/revisions/{id}"))), access);
    }
}
