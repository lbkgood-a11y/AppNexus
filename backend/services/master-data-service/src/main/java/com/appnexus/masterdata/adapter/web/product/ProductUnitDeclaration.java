package com.appnexus.masterdata.adapter.web.product;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 计量单位专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
public final class ProductUnitDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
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
                field("id","UUID","md_product_unit.id，服务端生成单位UUID"),
                field("tenantId","UUID","md_product_unit.tenant_id，可信租户归属"),
                field("code","TEXT","md_product_unit.code，租户内唯一编码，1至64个ASCII字符，创建后不可修改"),
                field("name","TEXT","md_product_unit.name，单位名称，必填，最多200字符"),
                field("dimensionCode","TEXT","md_product_unit.dimension_code，计量维度编码，必填，无默认值，不推导商品包装换算"),
                field("precisionScale","INTEGER","md_product_unit.precision_scale，显示精度，小数位0至12，默认0；不覆盖属性定义精度"),
                field("enabled","BOOLEAN","md_product_unit.enabled，默认启用，停用不删除历史单位"),
                field("version","LONG","md_product_unit.version，乐观锁版本，默认0，每次成功修改加1"),
                field("audit.createdBy","UUID","md_product_unit.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_product_unit.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_product_unit.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_product_unit.updated_at，数据库 UTC 修改时间"),
                field("conversion.id","UUID","md_product_unit_conversion.id，服务端生成换算关系UUID"),
                field("conversion.tenantId","UUID","md_product_unit_conversion.tenant_id，可信租户归属"),
                field("conversion.sourceUnitId","UUID","md_product_unit_conversion.source_unit_id，源单位UUID，与目标单位必须同维度"),
                field("conversion.targetUnitId","UUID","md_product_unit_conversion.target_unit_id，目标单位UUID，禁止与源相同"),
                field("conversion.factor","DECIMAL","md_product_unit_conversion.factor，目标数量等于源数量乘系数，必须正数，最多12位小数"),
                field("conversion.enabled","BOOLEAN","md_product_unit_conversion.enabled，默认启用，停用保留关系和历史审计"),
                field("conversion.version","LONG","md_product_unit_conversion.version，CAS版本，初始0，启停成功递增"),
                field("conversion.activeSource","UUID","md_product_unit_conversion.active_source，仅启用关系占用当前方向唯一空间，停用后可新增修正系数"),
                field("conversion.activeTarget","UUID","md_product_unit_conversion.active_target，当前启用目标单位，历史停用关系保留"),
                field("conversion.audit.createdBy","UUID","md_product_unit_conversion.created_by，可信创建账号，历史未知保留空值"),
                field("conversion.audit.createdAt","TIMESTAMP","md_product_unit_conversion.created_at，数据库 UTC 创建时间"),
                field("conversion.audit.updatedBy","UUID","md_product_unit_conversion.updated_by，可信修改账号，历史未知保留空值"),
                field("conversion.audit.updatedAt","TIMESTAMP","md_product_unit_conversion.updated_at，数据库 UTC 修改时间"),
                field("group.tenantId","UUID","md_product_unit_group.tenant_id，可信租户归属"),
                field("group.code","TEXT","md_product_unit_group.code，分组稳定编码，必填，创建后不可修改"),
                field("group.name","TEXT","md_product_unit_group.name，分组显示名称，必填，最多200字符"),
                field("group.version","LONG","md_product_unit_group.version，乐观锁版本，初始0，成功更新时递增"),
                field("group.audit.createdBy","UUID","md_product_unit_group.created_by，可信创建账号，历史未知保留空值"),
                field("group.audit.createdAt","TIMESTAMP","md_product_unit_group.created_at，数据库 UTC 创建时间"),
                field("group.audit.updatedBy","UUID","md_product_unit_group.updated_by，可信修改账号，历史未知保留空值"),
                field("group.audit.updatedAt","TIMESTAMP","md_product_unit_group.updated_at，数据库 UTC 修改时间"),
                field("group.id","LONG","md_product_unit_group.id，数据库生成的记录主键")));
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT","md_product_unit.created_by，授权审计名称解析"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT","md_product_unit.updated_by，授权审计名称解析"));
        fields.put("conversion.audit.createdByName",new ObjectFieldModel.Field("TEXT","md_product_unit_conversion.created_by，审计名称解析"));
        fields.put("conversion.audit.updatedByName",new ObjectFieldModel.Field("TEXT","md_product_unit_conversion.updated_by，审计名称解析"));
        fields.put("history.createdByName",new ObjectFieldModel.Field("TEXT","md_master_status_change.created_by，审计名称解析"));
        fields.put("conversion.sourceCode",new ObjectFieldModel.Field("TEXT","md_product_unit.code，与相同租户 source_unit_id 联查"));
        fields.put("conversion.targetCode",new ObjectFieldModel.Field("TEXT","md_product_unit.code，与相同租户 target_unit_id 联查"));
        fields.put("conversion.ok",new ObjectFieldModel.Field("BOOLEAN","单位换算状态 CAS 成功后的用例回执"));
        fields.put("calculation.quantity",new ObjectFieldModel.Field("DECIMAL","calculateConversion 请求的 quantity"));
        fields.put("calculation.exact",new ObjectFieldModel.Field("TEXT","UnitConversionRules.calculate 以提交数量乘批准系数"));
        fields.put("calculation.display",new ObjectFieldModel.Field("TEXT","UnitConversionRules.calculate 按目标单位精度 HALF_UP 舍入"));
        var unit=Set.of("id","code","name","dimensionCode","precisionScale","version","enabled","audit.createdBy","audit.createdAt","audit.updatedBy","audit.updatedAt");
        var list=new java.util.HashSet<>(unit);list.addAll(Set.of("audit.createdByName","audit.updatedByName"));
        var input=Set.of("code","name","dimensionCode","precisionScale","version");
        var history=new ObjectFieldModel.Access(Set.of("history.createdBy","history.createdAt","history.createdByName","history.version","history.beforeEnabled","history.afterEnabled"),Set.of());
        var conversion=new java.util.HashSet<>(Set.of("conversion.id","conversion.sourceUnitId","conversion.targetUnitId","conversion.sourceCode","conversion.targetCode","conversion.factor","conversion.enabled","conversion.version"));
        fields.keySet().stream().filter(key->key.startsWith("conversion.audit.")).forEach(conversion::add);
        return new ObjectFieldModel(fields,Map.ofEntries(
                Map.entry("list",new ObjectFieldModel.Access(list,Set.of())),Map.entry("create",new ObjectFieldModel.Access(unit,input)),
                Map.entry("update",new ObjectFieldModel.Access(unit,input)),Map.entry("setStatus",new ObjectFieldModel.Access(unit,Set.of("enabled","version"))),
                Map.entry("listGroups",new ObjectFieldModel.Access(Set.of("group.code","group.name","group.version"),Set.of())),
                Map.entry("createGroup",new ObjectFieldModel.Access(Set.of(),Set.of("group.code","group.name"))),
                Map.entry("renameGroup",new ObjectFieldModel.Access(Set.of(),Set.of("group.name","group.version"))),
                Map.entry("listConversions",new ObjectFieldModel.Access(conversion,Set.of())),
                Map.entry("createConversion",new ObjectFieldModel.Access(Set.of("conversion.id"),Set.of("conversion.sourceUnitId","conversion.targetUnitId","conversion.factor"))),
                Map.entry("setConversionStatus",new ObjectFieldModel.Access(Set.of("conversion.ok"),Set.of("conversion.enabled","conversion.version"))),
                Map.entry("calculateConversion",new ObjectFieldModel.Access(Set.of("calculation.exact","calculation.display"),Set.of())),
                Map.entry("readStatusHistory",history),Map.entry("readConversionStatusHistory",history)));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("masterdata.productunit", "", "计量单位", "Product units", List.of()),
                new DataResource("masterdata.productunit.group", "masterdata.productunit", "单位分组", "Unit groups", List.of()),
                new DataResource("masterdata.productunit.conversion", "masterdata.productunit", "单位换算", "Unit conversions", List.of())), Map.of());
        return new Descriptor("ProductUnit", "计量单位", "Product unit", "master-data", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("ProductUnit", "listGroups", "查询单位分组", "List unit groups", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "查询单位分组", "List unit groups", "GET", "/api/master-data/product-unit/groups")),
                operation("ProductUnit", "createGroup", "新增单位分组", "Create unit group", "masterdata.productunit:create",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "新增单位分组", "Create unit group", "POST", "/api/master-data/product-unit/groups")),
                operation("ProductUnit", "renameGroup", "编辑单位分组", "Rename unit group", "masterdata.productunit:update",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "编辑单位分组", "Rename unit group", "PUT", "/api/master-data/product-unit/groups/{code}")),
                operation("ProductUnit", "list", "查询计量单位", "List unit", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "查询计量单位", "List unit", "GET", "/api/master-data/product-unit")),
                operation("ProductUnit", "create", "新增计量单位", "Create unit", "masterdata.productunit:create",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "新增计量单位", "Create unit", "POST", "/api/master-data/product-unit")),
                operation("ProductUnit", "update", "编辑计量单位", "Update unit", "masterdata.productunit:update",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "编辑计量单位", "Update unit", "PUT", "/api/master-data/product-unit/{id}")),
                operation("ProductUnit", "readStatusHistory", "查看启停历史", "Read status history", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "查看启停历史", "Read status history", "GET", "/api/master-data/product-unit/{id}/status-history")),
                operation("ProductUnit", "readConversionStatusHistory", "查看启停历史", "Read status history", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "查看启停历史", "Read status history", "GET", "/api/master-data/product-unit/conversions/{id}/status-history")),
                operation("ProductUnit", "setStatus", "启停计量单位", "Set status", "masterdata.productunit:set_status",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "启停计量单位", "Set status", "PUT", "/api/master-data/product-unit/{id}/status")),
                operation("ProductUnit", "listConversions", "查询单位换算", "List conversions", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "查询单位换算", "List conversions", "GET", "/api/master-data/product-unit/conversions")),
                operation("ProductUnit", "createConversion", "新增单位换算", "Create conversion", "masterdata.productunit:convert",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "新增单位换算", "Create conversion", "POST", "/api/master-data/product-unit/conversions")),
                operation("ProductUnit", "setConversionStatus", "启停单位换算", "Set conversion status", "masterdata.productunit:convert",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "启停单位换算", "Set conversion status", "PUT", "/api/master-data/product-unit/conversions/{id}/status")),
                operation("ProductUnit", "calculateConversion", "计算单位换算", "Calculate conversion", "masterdata.productunit:read",
                        new PageOperation("master-data/product-unit", "/master-data/product-unit", "计算单位换算", "Calculate conversion", "GET", "/api/master-data/product-unit/conversions/{id}/calculate"))), access);
    }
}
