package com.appnexus.masterdata.adapter.web.product;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 属性模板专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
public final class ProductTemplateDeclaration implements Provider {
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
                field("id","UUID","md_product_template.id，模板UUID"),
                field("tenantId","UUID","md_product_template.tenant_id，可信租户归属"),
                field("code","TEXT","md_product_template.code，租户内模板编码，创建后不改"),
                field("name","TEXT","md_product_template.name，模板名称"),
                field("purpose","TEXT","md_product_template.purpose，模板用途：商品基础、规格轴、商品质量、商品扩展、普通货号属性或批次属性"),
                field("enabled","BOOLEAN","md_product_template.enabled，默认启用"),
                field("version","LONG","md_product_template.version，草稿编辑CAS版本"),
                field("audit.createdBy","UUID","md_product_template.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_product_template.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_product_template.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_product_template.updated_at，数据库 UTC 修改时间"),
                field("release.items.id","UUID","md_product_template_item.id，模板项UUID"),
                field("release.items.tenantId","UUID","md_product_template_item.tenant_id，可信租户归属"),
                field("release.items.templateVersionId","UUID","md_product_template_item.template_version_id，模板版本UUID"),
                field("release.items.attributeId","UUID","md_product_template_item.attribute_id，稳定属性UUID"),
                field("release.items.revisionId","UUID","md_product_template_item.attribute_revision_id，固定属性修订UUID"),
                field("release.items.groupCode","TEXT","md_product_template_item.group_code，发布时分组编码快照"),
                field("release.items.groupName","TEXT","md_product_template_item.group_name，发布时分组名称快照"),
                field("release.items.required","BOOLEAN","md_product_template_item.required_flag，启用时是否必填"),
                field("release.items.searchable","BOOLEAN","md_product_template_item.searchable，是否允许V1固定类型筛选"),
                field("release.items.allowCustom","BOOLEAN","md_product_template_item.allow_custom，枚举是否允许显式自定义值"),
                field("release.items.sortOrder","INTEGER","md_product_template_item.sort_order，显示顺序"),
                field("release.items.audit.createdBy","UUID","md_product_template_item.created_by，可信创建账号，历史未知保留空值"),
                field("release.items.audit.createdAt","TIMESTAMP","md_product_template_item.created_at，数据库 UTC 创建时间"),
                field("release.items.audit.updatedBy","UUID","md_product_template_item.updated_by，可信修改账号，历史未知保留空值"),
                field("release.items.audit.updatedAt","TIMESTAMP","md_product_template_item.updated_at，数据库 UTC 修改时间"),
                field("release.items.dataType","TEXT","md_product_template_item.data_type，固定属性修订数据类型，禁止客户端任意指定"),
                field("release.id","UUID","md_product_template_version.id，模板版本UUID"),
                field("release.tenantId","UUID","md_product_template_version.tenant_id，可信租户归属"),
                field("release.templateId","UUID","md_product_template_version.template_id，模板UUID"),
                field("release.versionNo","LONG","md_product_template_version.version_no，同模板版本号，从1递增"),
                field("release.state","TEXT","md_product_template_version.state，DRAFT/PUBLISHED/RETIRED"),
                field("release.description","TEXT","md_product_template_version.description，版本说明"),
                field("release.publishedAt","TIMESTAMP","md_product_template_version.published_at，发布UTC时间；草稿为空"),
                field("release.createdBy","UUID","md_product_template_version.created_by，可信创建账号，历史未知保留空值"),
                field("release.createdAt","TIMESTAMP","md_product_template_version.created_at，数据库 UTC 创建时间"),
                field("release.updatedBy","UUID","md_product_template_version.updated_by，可信修改账号，历史未知保留空值"),
                field("release.updatedAt","TIMESTAMP","md_product_template_version.updated_at，数据库 UTC 修改时间"),
                field("release.purpose","TEXT","md_product_template_version.purpose，模板用途快照，V1仅BASIC/QUALITY/EXTENSION")));
        fields.put("history.createdByName",new ObjectFieldModel.Field("TEXT","md_master_status_change.created_by，按授权解析账号显示名称"));
        var history=new ObjectFieldModel.Access(Set.of("history.version","history.beforeEnabled","history.afterEnabled","history.createdBy","history.createdByName","history.createdAt"),Set.of());
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT","md_product_template.created_by，审计名称解析"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT","md_product_template.updated_by，审计名称解析"));
        fields.put("release.items.name",new ObjectFieldModel.Field("TEXT","md_product_attribute_revision.name，与已固定的 revisionId 联查"));
        fields.put("ok",new ObjectFieldModel.Field("BOOLEAN","模板版本发布成功回执"));
        var row=new java.util.HashSet<>(Set.of("id","code","name","purpose","enabled","version"));
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(row::add);
        var input=Set.of("code","name","purpose","version");
        var draft=Set.of("version","release.description","release.items.attributeId","release.items.revisionId","release.items.groupCode","release.items.groupName","release.items.required","release.items.searchable","release.items.allowCustom","release.items.sortOrder");
        return new ObjectFieldModel(fields,Map.ofEntries(
                Map.entry("list",new ObjectFieldModel.Access(row,Set.of())),Map.entry("create",new ObjectFieldModel.Access(Set.of("id"),input)),
                Map.entry("update",new ObjectFieldModel.Access(Set.of(),input)),Map.entry("setStatus",new ObjectFieldModel.Access(Set.of(),Set.of("enabled","version"))),
                Map.entry("createVersion",new ObjectFieldModel.Access(Set.of("release.id","release.versionNo","release.purpose"),draft)),
                Map.entry("updateVersion",new ObjectFieldModel.Access(Set.of(),draft)),Map.entry("publish",new ObjectFieldModel.Access(Set.of("ok"),Set.of("version"))),
                Map.entry("retire",new ObjectFieldModel.Access(Set.of(),Set.of("version"))),
                Map.entry("readVersions",new ObjectFieldModel.Access(Set.of("release.id","release.versionNo","release.state","release.description","release.purpose","release.createdBy","release.createdAt","release.updatedBy","release.updatedAt"),Set.of())),
                Map.entry("readItems",new ObjectFieldModel.Access(Set.of("release.items.id","release.items.attributeId","release.items.revisionId","release.items.name","release.items.dataType","release.items.required","release.items.searchable","release.items.allowCustom","release.items.groupCode","release.items.groupName"),Set.of())),
                Map.entry("readStatusHistory",history)));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("masterdata.producttemplate", "", "属性模板", "Product templates", List.of()),
                new DataResource("masterdata.producttemplate.version", "masterdata.producttemplate", "模板版本", "Template versions", List.of()),
                new DataResource("masterdata.producttemplate.item", "masterdata.producttemplate", "模板项", "Template items", List.of())), Map.of());
        return new Descriptor("ProductTemplate", "属性模板", "Product templates", "master-data", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("ProductTemplate", "list", "查询属性模板", "List product templates", "masterdata.producttemplate:read",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "查询属性模板", "List product templates", "GET", "/api/master-data/product-template")),
                operation("ProductTemplate", "create", "新增属性模板", "Create product template", "masterdata.producttemplate:create",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "新增属性模板", "Create product template", "POST", "/api/master-data/product-template")),
                operation("ProductTemplate", "createVersion", "新增模板版本", "Create template version", "masterdata.producttemplate:update",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "新增模板版本", "Create template version", "POST", "/api/master-data/product-template/{id}/versions")),
                operation("ProductTemplate", "publish", "发布属性模板", "Publish product template", "masterdata.producttemplate:publish",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "发布属性模板", "Publish product template", "POST", "/api/master-data/product-template/versions/{id}/publish")),
                operation("ProductTemplate", "readVersions", "查看模板版本", "Read template versions", "masterdata.producttemplate:read",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "查看模板版本", "Read template versions", "GET", "/api/master-data/product-template/{id}/versions")),
                operation("ProductTemplate", "readItems", "查看模板项", "Read template items", "masterdata.producttemplate:read",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "查看模板项", "Read template items", "GET", "/api/master-data/product-template/versions/{id}/items")),
                operation("ProductTemplate", "update", "编辑模板定义", "Update template definition", "masterdata.producttemplate:update",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "编辑模板定义", "Update template definition", "PUT", "/api/master-data/product-template/{id}")),
                operation("ProductTemplate", "readStatusHistory", "查看启停历史", "Read status history", "masterdata.producttemplate:read",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "查看启停历史", "Read status history", "GET", "/api/master-data/product-template/{id}/status-history")),
                operation("ProductTemplate", "setStatus", "启停模板", "Set template status", "masterdata.producttemplate:set_status",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "启停模板", "Set template status", "PUT", "/api/master-data/product-template/{id}/status")),
                operation("ProductTemplate", "retire", "退役模板版本", "Retire template version", "masterdata.producttemplate:publish",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "退役模板版本", "Retire template version", "POST", "/api/master-data/product-template/versions/{id}/retire")),
                operation("ProductTemplate", "updateVersion", "编辑模板版本草稿", "Update template draft version", "masterdata.producttemplate:update",
                        new PageOperation("master-data/product-template", "/master-data/product-template", "编辑模板版本草稿", "Update template draft version", "PUT", "/api/master-data/product-template/versions/{id}"))), access);
    }
}
