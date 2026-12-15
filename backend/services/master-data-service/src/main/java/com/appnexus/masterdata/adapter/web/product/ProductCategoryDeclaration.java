package com.appnexus.masterdata.adapter.web.product;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 商品分类专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
public final class ProductCategoryDeclaration implements Provider {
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
                field("id","UUID","md_product_category.id，服务端生成分类UUID"),
                field("tenantId","UUID","md_product_category.tenant_id，可信租户归属"),
                field("code","TEXT","md_product_category.code，租户内唯一分类编码，创建后不可改"),
                field("name","TEXT","md_product_category.name，分类名称，必填，最多200字符"),
                field("parentId","UUID","md_product_category.parent_id，同租户父分类UUID，空表示根，根深度为1"),
                field("enabled","BOOLEAN","md_product_category.enabled，默认启用；有启用后代时禁止停用，不级联"),
                field("currentConfigId","UUID","md_product_category.current_config_id，当前已发布配置UUID；首次发布前为空"),
                field("version","LONG","md_product_category.version，聚合乐观锁版本，默认0，分类及配置发布同一版本控制"),
                field("audit.createdBy","UUID","md_product_category.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_product_category.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_product_category.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_product_category.updated_at，数据库 UTC 修改时间"),
                field("configuration.id","UUID","md_product_category_config.id，已发布配置UUID，创建后正文不可变"),
                field("configuration.tenantId","UUID","md_product_category_config.tenant_id，可信租户归属"),
                field("configuration.categoryId","UUID","md_product_category_config.category_id，配置所属分类UUID，同租户约束"),
                field("configuration.revision","LONG","md_product_category_config.revision_no，同分类发布修订，从1递增，不与分类CAS版本混用"),
                field("configuration.path","TEXT","md_product_category_config.display_path_snapshot，发布时分类路径快照，最多2000字符，不跟随移动改写"),
                field("configuration.serviceUnitRequired","BOOLEAN","md_product_category_config.service_unit_required，服务商品单位是否必填，默认false；实物始终必填"),
                field("configuration.publishedAt","TIMESTAMP","md_product_category_config.published_at，数据库UTC发布时间，微秒"),
                field("configuration.audit.createdBy","UUID","md_product_category_config.created_by，可信创建账号，历史未知保留空值"),
                field("configuration.audit.createdAt","TIMESTAMP","md_product_category_config.created_at，数据库 UTC 创建时间"),
                field("configuration.audit.updatedBy","UUID","md_product_category_config.updated_by，可信修改账号，历史未知保留空值"),
                field("configuration.audit.updatedAt","TIMESTAMP","md_product_category_config.updated_at，数据库 UTC 修改时间"),
                field("configItem.id","UUID","md_product_category_config_item.id，配置项UUID，发布时服务端完整物化"),
                field("configItem.tenantId","UUID","md_product_category_config_item.tenant_id，可信租户归属"),
                field("configItem.configId","UUID","md_product_category_config_item.config_id，固定分类配置UUID"),
                field("configItem.purpose","TEXT","md_product_category_config_item.purpose，BASIC/QUALITY/EXTENSION，均归商品主档"),
                field("configItem.templateVersionId","UUID","md_product_category_config_item.template_version_id，已绑定模板版本UUID"),
                field("configItem.templateItemId","UUID","md_product_category_config_item.template_item_id，固定模板项UUID"),
                field("configItem.attributeId","UUID","md_product_category_config_item.attribute_id，稳定属性UUID，用于跨四槽去重"),
                field("configItem.attributeRevisionId","UUID","md_product_category_config_item.attribute_revision_id，固定属性修订UUID"),
                field("configItem.dataType","TEXT","md_product_category_config_item.data_type，固定属性类型，复合外键约束"),
                field("configItem.audit.createdBy","UUID","md_product_category_config_item.created_by，可信创建账号，历史未知保留空值"),
                field("configItem.audit.createdAt","TIMESTAMP","md_product_category_config_item.created_at，数据库 UTC 创建时间"),
                field("configItem.audit.updatedBy","UUID","md_product_category_config_item.updated_by，可信修改账号，历史未知保留空值"),
                field("configItem.audit.updatedAt","TIMESTAMP","md_product_category_config_item.updated_at，数据库 UTC 修改时间"),
                field("configItem.ownerScope","TEXT","md_product_category_config_item.owner_scope，属性语义归属，SPEC固定规格，其余固定主档"),
                field("treeLock.tenantId","UUID","md_product_category_guard.tenant_id，可信租户归属"),
                field("treeLock.audit.createdBy","UUID","md_product_category_guard.created_by，可信创建账号，历史未知保留空值"),
                field("treeLock.audit.createdAt","TIMESTAMP","md_product_category_guard.created_at，数据库 UTC 创建时间"),
                field("treeLock.audit.updatedBy","UUID","md_product_category_guard.updated_by，可信修改账号，历史未知保留空值"),
                field("treeLock.audit.updatedAt","TIMESTAMP","md_product_category_guard.updated_at，数据库 UTC 修改时间"),
                field("treeLock.id","LONG","md_product_category_guard.id，数据库生成的记录主键"),
                field("binding.id","UUID","md_product_category_template.id，分类配置模板绑定UUID"),
                field("binding.tenantId","UUID","md_product_category_template.tenant_id，可信租户归属"),
                field("binding.configId","UUID","md_product_category_template.config_id，不可变分类配置UUID"),
                field("binding.purpose","TEXT","md_product_category_template.purpose，类目配置用途：商品属性和规格轴，或供下游采用的普通货号与批次默认模板"),
                field("binding.templateVersionId","UUID","md_product_category_template.template_version_id，已发布模板版本UUID"),
                field("binding.audit.createdBy","UUID","md_product_category_template.created_by，可信创建账号，历史未知保留空值"),
                field("binding.audit.createdAt","TIMESTAMP","md_product_category_template.created_at，数据库 UTC 创建时间"),
                field("binding.audit.updatedBy","UUID","md_product_category_template.updated_by，可信修改账号，历史未知保留空值"),
                field("binding.audit.updatedAt","TIMESTAMP","md_product_category_template.updated_at，数据库 UTC 修改时间")));
        fields.put("depth",new ObjectFieldModel.Field("INTEGER","ProductCatalogService.readTree 根据同租户 parent_id 关系计算深度"));
        fields.put("history.createdByName",new ObjectFieldModel.Field("TEXT","md_master_status_change.created_by，审计账号名称解析"));
        var statusHistory=new ObjectFieldModel.Access(Set.of("history.createdBy","history.createdAt","history.createdByName","history.version","history.beforeEnabled","history.afterEnabled"),Set.of());
        var config=new java.util.HashSet<>(Set.of("configuration.id","configuration.categoryId","configuration.revision","configuration.path","configuration.serviceUnitRequired",
                "configuration.audit.createdBy","configuration.audit.createdAt","configuration.audit.updatedBy","configuration.audit.updatedAt"));
        var publish=new java.util.HashSet<>(Set.of("version","configuration.serviceUnitRequired"));
        for(String purpose:List.of("BASIC","SPEC","QUALITY","EXTENSION","SKU","BATCH")){
            String key="configuration.templates."+purpose;
            fields.put(key,new ObjectFieldModel.Field("UUID","md_product_category_template.template_version_id，按 purpose="+purpose+" 选取的已发布模板版本"));
            config.add(key);publish.add(key);
        }
        var row=Set.of("id","code","name","parentId","depth","enabled","currentConfigId","version","audit.createdBy","audit.createdAt","audit.updatedBy","audit.updatedAt");
        var input=Set.of("code","name","parentId","version");
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(row,Set.of()),
                "create",new ObjectFieldModel.Access(row,input),"update",new ObjectFieldModel.Access(row,input),
                "setStatus",new ObjectFieldModel.Access(row,Set.of("version","enabled")),
                "readStatusHistory",statusHistory,"publishConfiguration",new ObjectFieldModel.Access(config,publish),
                "readConfiguration",new ObjectFieldModel.Access(config,Set.of())));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("masterdata.productcategory", "", "商品分类", "Product categories", List.of()),
                new DataResource("masterdata.productcategory.configuration", "masterdata.productcategory", "分类配置版本", "Category configurations", List.of())), Map.of());
        return new Descriptor("ProductCategory", "商品分类", "Product category", "master-data", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("ProductCategory", "list", "查询商品分类", "List category", "masterdata.productcategory:read",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "查询商品分类", "List category", "GET", "/api/master-data/product-category"),
                        new PageOperation("master-data/product", "/master-data/product", "查询商品分类", "List category", "GET", "/api/master-data/product-category"),
                        new PageOperation("master-data/product-sku", "/master-data/product-sku", "查询商品分类", "List category", "GET", "/api/master-data/product-category")),
                operation("ProductCategory", "create", "新增商品分类", "Create category", "masterdata.productcategory:create",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "新增商品分类", "Create category", "POST", "/api/master-data/product-category")),
                operation("ProductCategory", "update", "编辑商品分类", "Update category", "masterdata.productcategory:update",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "编辑商品分类", "Update category", "PUT", "/api/master-data/product-category/{id}")),
                operation("ProductCategory", "readStatusHistory", "查看启停历史", "Read status history", "masterdata.productcategory:read",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "查看启停历史", "Read status history", "GET", "/api/master-data/product-category/{id}/status-history")),
                operation("ProductCategory", "setStatus", "启停商品分类", "Set status", "masterdata.productcategory:set_status",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "启停商品分类", "Set status", "PUT", "/api/master-data/product-category/{id}/status")),
                operation("ProductCategory", "publishConfiguration", "发布分类配置", "Publish configuration", "masterdata.productcategory:publish",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "发布分类配置", "Publish configuration", "POST", "/api/master-data/product-category/{id}/configurations")),
                operation("ProductCategory", "readConfiguration", "查看分类配置", "Read configuration", "masterdata.productcategory:read",
                        new PageOperation("master-data/product-category", "/master-data/product-category", "查看分类配置", "Read configuration", "GET", "/api/master-data/product-category/{id}/configurations/{configId}"))), access);
    }
}
