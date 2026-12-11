package com.appnexus.masterdata.api.masterdata;

import com.appnexus.contracts.businessobject.BusinessObjects.DataAccess;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import com.appnexus.platform.configuration.BusinessValueCatalog;
import java.util.*;

/** 客商和仓库主档的原 Provider 使用此契约描述相同的主档形状、各自的明细及实际引用来源。 */
public final class MasterProfileFields {
    private MasterProfileFields() {}

    /**
     * @param kind 当前 Provider 所属主档，仅支持已经接入的客商或仓库
     * @param dataAccess 同一声明中的受保护字段，用于产生操作可读的权限模式提示
     * @return 包含实际列、派生值及操作字段上限的不可变模型
     */
    public static ObjectFieldModel build(MasterData.Kind kind, DataAccess dataAccess) {
        boolean partner=kind==MasterData.Kind.PARTNER;
        if(!partner && kind!=MasterData.Kind.WAREHOUSE)throw new IllegalArgumentException("主档类型不适用");
        Map<String,Field> fields=new LinkedHashMap<>(partner?partnerColumns():warehouseColumns());
        var writable=new HashSet<>(Set.of("code","name","organizationId","version"));
        var readable=new HashSet<>(Set.of("id","code","name","organizationId","version","enabled"));
        fields.keySet().stream().filter(key->key.startsWith("attributes.")).forEach(writable::add);
        if(partner){
            writable.addAll(Set.of("contacts.id","bankAccounts.id"));
            fields.keySet().stream().filter(key->key.startsWith("contacts.values.")||key.startsWith("bankAccounts.values.")).forEach(writable::add);
        }
        readable.addAll(writable);
        for(String prefix:partner?List.of("","contacts.","bankAccounts."):List.of("")){
            for(String time:List.of("created","updated")){
                fields.put(prefix+"audit."+time+"ByName",new Field("TEXT","统一审计名称解析根据 "+prefix+"audit."+time+"By 返回授权名称"));
            }
            fields.keySet().stream().filter(key->key.startsWith(prefix+"audit.")).forEach(readable::add);
        }
        fields.put("history.createdByName",new Field("TEXT","md_master_status_change.created_by，授权审计名称解析"));
        var history=new Access(Set.of("history.beforeEnabled","history.afterEnabled","history.version","history.createdBy","history.createdAt","history.createdByName"),Set.of());
        for(var resource:dataAccess.resources())for(var field:resource.fields()){
            String key=restrictionPrefix(resource.resource())+field.field();
            fields.put(key,new Field("ENUM","统一权限模型 "+resource.resource()+" 的 "+field.field()+" 字段保护模式"));
            readable.add(key);
        }
        var optionFields=partner?BusinessValueCatalog.PARTNER:BusinessValueCatalog.WAREHOUSE;
        optionFields.forEach((property,dictionary)->{
            for(String key:List.of("value","name","enabled")){
                String path="options."+property+"."+key;
                fields.put(path,new Field(key.equals("enabled")?"BOOLEAN":"TEXT","BusinessValueCatalog 读取租户有效字典 "+dictionary+" 的 "+key));
                readable.add(path);
            }
        });
        for(String key:List.of("code","name","countryCode","parentCode","enabled")){
            fields.put("geography."+key,new Field(key.equals("enabled")?"BOOLEAN":"TEXT","GeographyCatalog.Node 的授权地理投影 "+key));
            readable.add("geography."+key);
        }
        for(String key:List.of("id","name")){
            fields.put("organizations."+key,new Field(key.equals("id")?"UUID":"TEXT","DataAccessReferences.Organization 的授权归属候选 "+key));
            readable.add("organizations."+key);
        }
        fields.put("organizationName",new Field("TEXT","组织名称按本行 organizationId 授权回填"));readable.add("organizationName");
        var names=partner?Map.of("natureName","attributes.nature","customerLevelName","attributes.customerLevel","registeredCurrencyName","attributes.registeredCurrency",
                "staffSizeName","attributes.staffSize","partnerTypeName","attributes.partnerType","contacts.contactTypeName","contacts.values.contactType",
                "bankAccounts.currencyName","bankAccounts.values.currency","countryRegionName","attributes.countryRegion","registeredPlaceName","attributes.registeredPlace"):
                Map.of("warehouseTypeName","attributes.warehouseType","operatingModeName","attributes.operatingMode","regionName","attributes.region");
        names.forEach((key,source)->{fields.put(key,new Field("TEXT","ResponseReferenceNames 授权解析 "+source));readable.add(key);});
        Map<String,Access> operations=new LinkedHashMap<>();
        operations.put("list",new Access(readable,Set.of()));operations.put("create",new Access(Set.of("id"),writable));
        operations.put("update",new Access(Set.of(),writable));operations.put("setStatus",new Access(Set.of(),Set.of("enabled","version")));
        operations.put("readStatusHistory",history);
        if(!partner){
            var restrictions=readable.stream().filter(key->key.startsWith("restrictions.")).collect(java.util.stream.Collectors.toSet());
            operations.put("fieldRestrictions",new Access(restrictions,Set.of()));
            fields.put("login.warehouseId",new Field("UUID","selectLogin 请求的仓库标识，须经独立选仓范围复核"));
            for(String key:List.of("id","name","code"))fields.put("login."+key,new Field(key.equals("id")?"UUID":"TEXT","md_warehouse."+key+"，登录选仓授权投影"));
            operations.put("selectLogin",new Access(Set.of("login.id","login.name","login.code"),Set.of("login.warehouseId")));
            fields.put("map.key",new Field("TEXT","AmapProxyController.configuration 读取浏览器地图键；服务端安全密钥仅用于代理"));
            fields.put("map.serviceHost",new Field("TEXT","AmapProxyController.configuration 给出的同源代理路径"));
            fields.put("map.content",new Field("BINARY_STREAM","AmapProxyController.proxy 核验目标、限额和类型后的地图资源"));
            operations.put("mapConfiguration",new Access(Set.of("map.key","map.serviceHost"),Set.of()));
            operations.put("mapProxy",new Access(Set.of("map.content"),Set.of()));
        }
        return new ObjectFieldModel(fields,operations);
    }

    /** 权限资源编码作为字典键，不允许由请求拼接到字段路径；仅映射已声明的保护资源。 */
    public static String restrictionPrefix(String resource){return "restrictions."+resource.replace('.','_')+".";}

    /** 只处理用例已经完成行范围、脱敏及明细授权的返回值，保留原线上的资源编码。 */
    public static Map<String,Object> restrictions(Access access,Map<?,?> source){
        var result=new LinkedHashMap<String,Object>();
        source.forEach((resource,value)->{
            if(!(resource instanceof String code)||!(value instanceof Map<?,?> modes))return;
            String prefix=restrictionPrefix(code);
            if(access.readable().stream().anyMatch(field->field.startsWith(prefix)))result.put(code,access.project(modes,prefix));
        });
        return result;
    }

    /** 对已授权的主档或权限候选行执行操作字段上限，不从客户端读取授权。 */
    public static Map<String,Object> row(Access access,Map<?,?> source){
        var result=access.project(source,"");
        if(source.get("fieldRestrictions") instanceof Map<?,?> modes && access.readable().stream().anyMatch(key->key.startsWith("restrictions.")))
            result.put("fieldRestrictions",restrictions(access,modes));
        return result;
    }

    /** 已授权视图的实际形状；调用方先完成 DTO 到普通 JSON 值的转换。 */
    public enum View { RECORDS, OPTIONS, GEOGRAPHY, DATA_ACCESS, ORGANIZATIONS, HISTORY }

    /**
     * @param model 原 Provider 字段声明
     * @param view 当前固定入口分支，只处理原用例返回的形状
     * @param plain 已经通过行范围、字段脱敏、历史权限检查的 JSON 兼容值
     * @return 操作许可的最终业务字段，分页信封保留授权结果总数
     */
    public static Object view(ObjectFieldModel model,View view,Object plain){
        Access access=model.operations().get(view==View.HISTORY?"readStatusHistory":"list");
        return switch(view){
            case RECORDS,HISTORY -> {
                Map<?,?> page=(Map<?,?>)plain;
                var rows=((List<?>)page.get("rows")).stream().map(item->view==View.HISTORY?
                        access.project((Map<?,?>)item,"history."):row(access,(Map<?,?>)item)).toList();
                yield Map.of("rows",rows,"total",page.get("total"));
            }
            case GEOGRAPHY,ORGANIZATIONS -> ((List<?>)plain).stream().map(item->
                    access.project((Map<?,?>)item,view==View.GEOGRAPHY?"geography.":"organizations.")).toList();
            case DATA_ACCESS -> row(access,(Map<?,?>)plain);
            case OPTIONS -> access.project((Map<?,?>)plain,"options.");
        };
    }

    private static Map.Entry<String,Field> field(String key,String type,String source){return Map.entry(key,new Field(type,source));}
    private static Map<String,Field> partnerColumns(){return Map.ofEntries(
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
                field("id","UUID","md_partner.id，档案 UUID，服务端生成"),
                field("tenantId","UUID","md_partner.tenant_id，可信租户归属"),
                field("code","TEXT","md_partner.code，租户内同类唯一编码，创建后不可修改"),
                field("name","TEXT","md_partner.name，业务名称，必填，最多 200 字符"),
                field("attributes.partnerType","TEXT","md_partner.partner_type，客商多角色，逗号分隔固定角色编码；必填，无业务默认值；历史 BOTH 表示客户兼供应商"),
                field("attributes.creditCode","TEXT","md_partner.credit_code，统一社会信用代码，最多 500 字符，缺省空；不作为跨租户共享标识"),
                field("attributes.contactName","TEXT","md_partner.contact_name，业务联系人，最多 500 字符，缺省空"),
                field("attributes.phone","TEXT","md_partner.phone，联系电话文本，最多 500 字符，缺省空，不转换数字以保留区号"),
                field("attributes.address","TEXT","md_partner.address，业务地址，最多 500 字符，缺省空"),
                field("enabled","BOOLEAN","md_partner.enabled，缺省启用；停用仅限制未来业务使用，不删除历史资料"),
                field("version","LONG","md_partner.version，乐观锁版本，缺省 0，每次修改递增 1"),
                field("audit.createdBy","UUID","md_partner.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_partner.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_partner.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_partner.updated_at，数据库 UTC 修改时间"),
                field("attributes.registeredPlace","TEXT","md_partner.registered_place，注册地"),
                field("attributes.countryRegion","TEXT","md_partner.country_region，国别地区"),
                field("attributes.nature","TEXT","md_partner.nature，客商性质"),
                field("attributes.listed","TEXT","md_partner.listed，是否上市，true/false；空表示未记录"),
                field("attributes.chineseName","TEXT","md_partner.chinese_name，中文名称"),
                field("attributes.englishName","TEXT","md_partner.english_name，英文名称"),
                field("attributes.shortName","TEXT","md_partner.short_name，客商简称"),
                field("attributes.customerLevel","TEXT","md_partner.customer_level，客户等级"),
                field("attributes.legalRepresentative","TEXT","md_partner.legal_representative，法人代表"),
                field("attributes.legalId","TEXT","md_partner.legal_id，法人代表身份证"),
                field("attributes.controller","TEXT","md_partner.controller，实际控制人"),
                field("attributes.establishedOn","TEXT","md_partner.established_on，成立日期，YYYY-MM-DD；空表示未知"),
                field("attributes.registeredCurrency","TEXT","md_partner.registered_currency，注册币种，ISO 4217 三字母代码"),
                field("attributes.registeredCapital","TEXT","md_partner.registered_capital，注册资本，单位万元，非负，最多六位小数；空表示未知"),
                field("attributes.taxNumber","TEXT","md_partner.tax_number，税则号"),
                field("attributes.organizationCode","TEXT","md_partner.organization_code，组织机构代码证号"),
                field("attributes.productsServices","TEXT","md_partner.products_services，产品或服务"),
                field("attributes.staffSize","TEXT","md_partner.staff_size，客户人员规模"),
                field("attributes.fax","TEXT","md_partner.fax，传真"),
                field("attributes.remarks","TEXT","md_partner.remarks，备注"),
                field("organizationId","UUID","md_partner.organization_id，客商归属组织UUID；历史未知为NULL，仅当前租户全部范围可读取，新增必填可信租户启用组织"),
                field("bankAccounts.id","UUID","md_partner_bank_account.id，明细 UUID，服务端生成"),
                field("bankAccounts.tenantId","UUID","md_partner_bank_account.tenant_id，可信租户归属"),
                field("bankAccounts.partnerId","UUID","md_partner_bank_account.partner_id，所属客商 UUID，跟随父对象权限及版本"),
                field("bankAccounts.values.taxAccount","TEXT","md_partner_bank_account.tax_account，税务专用账号，true/false"),
                field("bankAccounts.values.basicAccount","TEXT","md_partner_bank_account.basic_account，基本户，true/false；同客商最多一条 true"),
                field("bankAccounts.values.isDefault","TEXT","md_partner_bank_account.is_default，默认账号，true/false；同客商最多一条 true"),
                field("bankAccounts.values.bankName","TEXT","md_partner_bank_account.bank_name，银行名称"),
                field("bankAccounts.values.accountNumber","TEXT","md_partner_bank_account.account_number，银行账号，按文本保存保留前导零"),
                field("bankAccounts.values.accountAlias","TEXT","md_partner_bank_account.account_alias，账号别名"),
                field("bankAccounts.values.currency","TEXT","md_partner_bank_account.currency，币种，ISO 4217 三字母大写代码"),
                field("bankAccounts.values.cnaps","TEXT","md_partner_bank_account.cnaps，银行 CNAPS 号，空或十二位数字"),
                field("bankAccounts.values.swiftCode","TEXT","md_partner_bank_account.swift_code，SWIFT Code，空或八/十一位标准代码"),
                field("bankAccounts.values.remarks","TEXT","md_partner_bank_account.remarks，备注"),
                field("bankAccounts.audit.createdBy","UUID","md_partner_bank_account.created_by，可信创建账号，历史未知保留空值"),
                field("bankAccounts.audit.createdAt","TIMESTAMP","md_partner_bank_account.created_at，数据库 UTC 创建时间"),
                field("bankAccounts.audit.updatedBy","UUID","md_partner_bank_account.updated_by，可信修改账号，历史未知保留空值"),
                field("bankAccounts.audit.updatedAt","TIMESTAMP","md_partner_bank_account.updated_at，数据库 UTC 修改时间"),
                field("bankAccounts.deleted","BOOLEAN","md_partner_bank_account.deleted，明细逻辑删除标记，默认 false；删除保留历史及最后修改审计"),
                field("contacts.id","UUID","md_partner_contact.id，明细 UUID，服务端生成"),
                field("contacts.tenantId","UUID","md_partner_contact.tenant_id，可信租户归属"),
                field("contacts.partnerId","UUID","md_partner_contact.partner_id，所属客商 UUID，跟随父对象权限及版本"),
                field("contacts.values.contactType","TEXT","md_partner_contact.contact_type，联系人类型"),
                field("contacts.values.contactName","TEXT","md_partner_contact.contact_name，联系人名称"),
                field("contacts.values.phone","TEXT","md_partner_contact.phone，联系人电话"),
                field("contacts.values.address","TEXT","md_partner_contact.address，联系人地址"),
                field("contacts.values.isDefault","TEXT","md_partner_contact.is_default，默认联系人，true/false；同客商最多一条 true"),
                field("contacts.values.email","TEXT","md_partner_contact.email，联系人邮箱"),
                field("contacts.values.remarks","TEXT","md_partner_contact.remarks，备注"),
                field("contacts.audit.createdBy","UUID","md_partner_contact.created_by，可信创建账号，历史未知保留空值"),
                field("contacts.audit.createdAt","TIMESTAMP","md_partner_contact.created_at，数据库 UTC 创建时间"),
                field("contacts.audit.updatedBy","UUID","md_partner_contact.updated_by，可信修改账号，历史未知保留空值"),
                field("contacts.audit.updatedAt","TIMESTAMP","md_partner_contact.updated_at，数据库 UTC 修改时间"),
                field("contacts.deleted","BOOLEAN","md_partner_contact.deleted，明细逻辑删除标记，默认 false；删除保留历史及最后修改审计"));}
    private static Map<String,Field> warehouseColumns(){return Map.ofEntries(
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
                field("id","UUID","md_warehouse.id，档案 UUID，服务端生成"),
                field("tenantId","UUID","md_warehouse.tenant_id，可信租户归属"),
                field("code","TEXT","md_warehouse.code，租户内同类唯一编码，创建后不可修改"),
                field("name","TEXT","md_warehouse.name，业务名称，必填，最多 200 字符"),
                field("attributes.address","TEXT","md_warehouse.address，业务地址，最多 500 字符，缺省空"),
                field("attributes.contactName","TEXT","md_warehouse.contact_name，业务联系人，最多 500 字符，缺省空"),
                field("attributes.phone","TEXT","md_warehouse.phone，联系电话文本，最多 500 字符，缺省空，不转换数字以保留区号"),
                field("enabled","BOOLEAN","md_warehouse.enabled，缺省启用；停用仅限制未来业务使用，不删除历史资料"),
                field("version","LONG","md_warehouse.version，乐观锁版本，缺省 0，每次修改递增 1"),
                field("audit.createdBy","UUID","md_warehouse.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_warehouse.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_warehouse.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_warehouse.updated_at，数据库 UTC 修改时间"),
                field("attributes.shortCode","TEXT","md_warehouse.short_code，简码；缺省空表示未记录"),
                field("attributes.shortName","TEXT","md_warehouse.short_name，简称；缺省空表示未记录"),
                field("attributes.warehouseType","TEXT","md_warehouse.warehouse_type，仓库类型；缺省空表示未记录；租户业务字典稳定值"),
                field("attributes.totalArea","TEXT","md_warehouse.total_area，总面积（平方米）；缺省空表示未记录；非负，最多18位整数及6位小数"),
                field("attributes.capacity","TEXT","md_warehouse.capacity，库容（吨）；缺省空表示未记录；非负，最多18位整数及6位小数"),
                field("attributes.logisticsOrganization","TEXT","md_warehouse.logistics_organization，所属物流组织；缺省空表示未记录"),
                field("attributes.contactTitle","TEXT","md_warehouse.contact_title，联系人职务；缺省空表示未记录"),
                field("attributes.email","TEXT","md_warehouse.email，联系邮箱；缺省空表示未记录"),
                field("attributes.longitude","TEXT","md_warehouse.longitude，经度；缺省空表示未记录；单位度，范围-180至180，最多6位小数，须成对填写"),
                field("attributes.latitude","TEXT","md_warehouse.latitude，纬度；缺省空表示未记录；单位度，范围-90至90，最多6位小数，须成对填写"),
                field("attributes.region","TEXT","md_warehouse.region，所在区域；缺省空表示未记录"),
                field("attributes.builtOn","TEXT","md_warehouse.built_on，建成日期；缺省空表示未记录；YYYY-MM-DD业务日期，不作时区转换"),
                field("attributes.openedOn","TEXT","md_warehouse.opened_on，启用日期；缺省空表示未记录；YYYY-MM-DD业务日期，不作时区转换"),
                field("attributes.introduction","TEXT","md_warehouse.introduction，仓库简介；缺省空表示未记录"),
                field("attributes.structureDescription","TEXT","md_warehouse.structure_description，仓库结构说明；缺省空表示未记录"),
                field("attributes.operatingMode","TEXT","md_warehouse.operating_mode，经营模式；缺省空表示未记录；租户业务字典稳定值"),
                field("attributes.billAddress","TEXT","md_warehouse.bill_address，磅单仓库地址；缺省空表示未记录"),
                field("attributes.remarks","TEXT","md_warehouse.remarks，备注；缺省空表示未记录"),
                field("attributes.partner","TEXT","md_warehouse.partner，合作方；缺省空表示未记录"),
                field("attributes.owner","TEXT","md_warehouse.owner，产权方；缺省空表示未记录"),
                field("attributes.ownershipCertificate","TEXT","md_warehouse.ownership_certificate，产权证明；缺省空表示未记录"),
                field("attributes.personalGuarantee","TEXT","md_warehouse.personal_guarantee，是否个人担保；缺省空表示未记录；true/false"),
                field("attributes.wholeLease","TEXT","md_warehouse.whole_lease，是否整租；缺省空表示未记录；true/false"),
                field("attributes.leaseChainDescription","TEXT","md_warehouse.lease_chain_description，租赁链条说明；缺省空表示未记录"),
                field("attributes.subleaseDescription","TEXT","md_warehouse.sublease_description，可转租说明；缺省空表示未记录"),
                field("attributes.otherStorageDescription","TEXT","md_warehouse.other_storage_description，其它存货方说明；缺省空表示未记录"),
                field("attributes.pledgee","TEXT","md_warehouse.pledgee，卸货方；缺省空表示未记录"),
                field("organizationId","UUID","md_warehouse.organization_id，本租户权威归属组织UUID；未知归属为NULL，组织范围不匹配空值；按仓库记录或全部授权仍可访问"));}
}