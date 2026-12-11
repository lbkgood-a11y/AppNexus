package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 业务字典专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class BusinessDictionaryDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("id","UUID","tenant_dictionary.id，业务端口持久化记录"),
                field("tenantId","UUID","tenant_dictionary.tenant_id，可信租户归属"),
                field("code","TEXT","tenant_dictionary.code，业务端口持久化记录"),
                field("name","TEXT","tenant_dictionary.name，业务端口持久化记录"),
                field("description","TEXT","tenant_dictionary.description，业务端口持久化记录"),
                field("status","TEXT","tenant_dictionary.status，业务端口持久化记录"),
                field("sortOrder","INTEGER","tenant_dictionary.sort_order，业务端口持久化记录"),
                field("version","LONG","tenant_dictionary.version，业务端口持久化记录"),
                field("audit.createdBy","UUID","tenant_dictionary.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","tenant_dictionary.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","tenant_dictionary.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","tenant_dictionary.updated_at，数据库 UTC 修改时间"),
                field("deletedBy","UUID","tenant_dictionary.deleted_by，业务端口持久化记录"),
                field("deletedAt","TIMESTAMP","tenant_dictionary.deleted_at，业务端口持久化记录"),
                field("change.id","LONG","tenant_dictionary_audit.id，业务端口持久化记录"),
                field("change.tenantId","UUID","tenant_dictionary_audit.tenant_id，可信租户归属"),
                field("change.dictionaryId","UUID","tenant_dictionary_audit.dictionary_id，业务端口持久化记录"),
                field("change.itemId","UUID","tenant_dictionary_audit.item_id，业务端口持久化记录"),
                field("change.actorAccountId","UUID","tenant_dictionary_audit.actor_account_id，业务端口持久化记录"),
                field("change.action","TEXT","tenant_dictionary_audit.action，业务端口持久化记录"),
                field("change.occurredAt","TIMESTAMP","tenant_dictionary_audit.occurred_at，业务端口持久化记录"),
                field("change.audit.createdBy","UUID","tenant_dictionary_audit.created_by，可信创建账号，历史未知保留空值"),
                field("change.audit.createdAt","TIMESTAMP","tenant_dictionary_audit.created_at，数据库 UTC 创建时间"),
                field("change.audit.updatedBy","UUID","tenant_dictionary_audit.updated_by，可信修改账号，历史未知保留空值"),
                field("change.audit.updatedAt","TIMESTAMP","tenant_dictionary_audit.updated_at，数据库 UTC 修改时间"),
                field("item.id","UUID","tenant_dictionary_item.id，业务端口持久化记录"),
                field("item.tenantId","UUID","tenant_dictionary_item.tenant_id，可信租户归属"),
                field("item.dictionaryId","UUID","tenant_dictionary_item.dictionary_id，业务端口持久化记录"),
                field("item.parentId","UUID","tenant_dictionary_item.parent_id，业务端口持久化记录"),
                field("item.code","TEXT","tenant_dictionary_item.code，业务端口持久化记录"),
                field("item.value","TEXT","tenant_dictionary_item.item_value，业务端口持久化记录"),
                field("item.name","TEXT","tenant_dictionary_item.name，业务端口持久化记录"),
                field("item.description","TEXT","tenant_dictionary_item.description，业务端口持久化记录"),
                field("item.status","TEXT","tenant_dictionary_item.status，业务端口持久化记录"),
                field("item.sortOrder","INTEGER","tenant_dictionary_item.sort_order，业务端口持久化记录"),
                field("item.version","LONG","tenant_dictionary_item.version，业务端口持久化记录"),
                field("item.audit.createdBy","UUID","tenant_dictionary_item.created_by，可信创建账号，历史未知保留空值"),
                field("item.audit.createdAt","TIMESTAMP","tenant_dictionary_item.created_at，数据库 UTC 创建时间"),
                field("item.audit.updatedBy","UUID","tenant_dictionary_item.updated_by，可信修改账号，历史未知保留空值"),
                field("item.audit.updatedAt","TIMESTAMP","tenant_dictionary_item.updated_at，数据库 UTC 修改时间"),
                field("item.deletedBy","UUID","tenant_dictionary_item.deleted_by，业务端口持久化记录"),
                field("item.deletedAt","TIMESTAMP","tenant_dictionary_item.deleted_at，业务端口持久化记录"),
                field("item.platformItemId","UUID","tenant_dictionary_item.platform_item_id，对应的平台基础项主键，租户扩展为空"),
                field("item.platformNameOverride","TEXT","tenant_dictionary_item.platform_name_override，租户覆盖的平台项显示名称，空值表示继承平台名称"),
                field("use.tenantId","UUID","tenant_dictionary_item_reference.tenant_id，可信租户归属"),
                field("use.itemId","UUID","tenant_dictionary_item_reference.item_id，业务端口持久化记录"),
                field("use.consumer","TEXT","tenant_dictionary_item_reference.consumer，业务端口持久化记录"),
                field("use.referenceKey","TEXT","tenant_dictionary_item_reference.reference_key，业务端口持久化记录"),
                field("use.audit.createdAt","TIMESTAMP","tenant_dictionary_item_reference.created_at，数据库 UTC 创建时间"),
                field("use.audit.createdBy","UUID","tenant_dictionary_item_reference.created_by，可信创建账号，历史未知保留空值"),
                field("use.audit.updatedBy","UUID","tenant_dictionary_item_reference.updated_by，可信修改账号，历史未知保留空值"),
                field("use.audit.updatedAt","TIMESTAMP","tenant_dictionary_item_reference.updated_at，数据库 UTC 修改时间"),
                field("use.id","LONG","tenant_dictionary_item_reference.id，数据库生成的记录主键")));
        for(String prefix:List.of("","item.")){
            String table=prefix.isEmpty()?"tenant_dictionary":"tenant_dictionary_item";
            fields.put(prefix+"updatedAt",new ObjectFieldModel.Field("TIMESTAMP",table+".updated_at，主投影的最近更新时间"));
            fields.put(prefix+"audit.createdByName",new ObjectFieldModel.Field("TEXT",table+".created_by，经授权解析显示名称"));
            fields.put(prefix+"audit.updatedByName",new ObjectFieldModel.Field("TEXT",table+".updated_by，经授权解析显示名称"));
        }
        var dictionary=Set.of("id","code","name","description","status","sortOrder","version","updatedAt");
        var item=new java.util.HashSet<>(Set.of("item.id","item.dictionaryId","item.parentId","item.code","item.value","item.name",
                "item.description","item.status","item.sortOrder","item.version","item.updatedAt"));
        var create=Set.of("code","name","description","sortOrder");
        var createItem=Set.of("item.parentId","item.code","item.value","item.name","item.description","item.sortOrder");
        var list=new java.util.HashSet<>(dictionary);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var items=new java.util.HashSet<>(item);fields.keySet().stream().filter(key->key.startsWith("item.audit.")).forEach(items::add);
        fields.put("item.referenced",new ObjectFieldModel.Field("BOOLEAN","tenant_dictionary_item_reference.item_id，按租户与字典项检查当前引用"));
        item.add("item.referenced");items.add("item.referenced");
        return new ObjectFieldModel(fields,Map.ofEntries(
                Map.entry("list",new ObjectFieldModel.Access(list,Set.of())),Map.entry("items",new ObjectFieldModel.Access(items,Set.of())),
                Map.entry("lookup",new ObjectFieldModel.Access(item,Set.of())),
                Map.entry("partnerItems",new ObjectFieldModel.Access(Set.of("item.code","item.value","item.name"),Set.of())),
                Map.entry("create",new ObjectFieldModel.Access(dictionary,create)),Map.entry("createItem",new ObjectFieldModel.Access(item,createItem)),
                Map.entry("update",new ObjectFieldModel.Access(dictionary,Set.of("name","description","status","sortOrder","version"))),
                Map.entry("updateItem",new ObjectFieldModel.Access(item,Set.of("item.parentId","item.name","item.description","item.status","item.sortOrder","item.version"))),
                Map.entry("delete",new ObjectFieldModel.Access(Set.of(),Set.of("version"))),Map.entry("deleteItem",new ObjectFieldModel.Access(Set.of(),Set.of("item.version")))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("configuration.dictionary", "", "业务字典", "Business dictionaries", List.of()),
                new DataResource("configuration.dictionary.item", "configuration.dictionary", "字典项", "Dictionary items", List.of())), Map.of());
        return new Descriptor("BusinessDictionary", "业务字典", "Business Dictionary", "configuration", 2, Category.MASTER_DATA, List.of(), List.of(
                operation("BusinessDictionary", "list", "业务字典：查看列表", "Read dictionaries and items", "configuration.dictionary:read",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：查看列表", "Read dictionaries and items", "GET", "/api/configuration/dictionaries")),
                operation("BusinessDictionary", "create", "业务字典：新增", "Create dictionaries", "configuration.dictionary:create",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：新增", "Create dictionaries", "POST", "/api/configuration/dictionaries")),
                operation("BusinessDictionary", "update", "业务字典：修改", "Update dictionaries", "configuration.dictionary:update",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：修改", "Update dictionaries", "PUT", "/api/configuration/dictionaries/{dictionaryId}")),
                operation("BusinessDictionary", "delete", "业务字典：删除", "Delete dictionaries", "configuration.dictionary:delete",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：删除", "Delete dictionaries", "DELETE", "/api/configuration/dictionaries/{dictionaryId}")),
                operation("BusinessDictionary", "items", "业务字典：查看字典项", "Read dictionaries and items", "configuration.dictionary:read",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：查看字典项", "Read dictionaries and items", "GET", "/api/configuration/dictionaries/{dictionaryId}/items")),
                operation("BusinessDictionary", "lookup", "业务字典：按编码查询", "Read dictionaries and items", "configuration.dictionary:read",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "业务字典：按编码查询", "Read dictionaries and items", "GET", "/api/configuration/dictionaries/lookup/{code}")),
                DedicatedOperations.operation("BusinessDictionary", "createItem", "字典项：新增", "Create dictionary items", "configuration.dictionary:item_create",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "字典项：新增", "Create dictionary items", "POST", "/api/configuration/dictionaries/{dictionaryId}/items")),
                DedicatedOperations.operation("BusinessDictionary", "updateItem", "字典项：修改", "Update dictionary items", "configuration.dictionary:item_update",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "字典项：修改", "Update dictionary items", "PUT", "/api/configuration/dictionaries/{dictionaryId}/items/{itemId}")),
                DedicatedOperations.operation("BusinessDictionary", "deleteItem", "字典项：删除", "Delete dictionary items", "configuration.dictionary:item_delete",
                        new PageOperation("configuration/dictionaries", "/configuration/dictionaries", "字典项：删除", "Delete dictionary items", "DELETE", "/api/configuration/dictionaries/{dictionaryId}/items/{itemId}")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessDictionary", "partnerItems", "合作方字典项", "Partner dictionary items", "SCOPE_dictionaries:read")), access);
    }
}
