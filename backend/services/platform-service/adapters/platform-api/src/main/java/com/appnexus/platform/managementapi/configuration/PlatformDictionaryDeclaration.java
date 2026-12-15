package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台共享字典的唯一对象声明，读取与维护按真实平台操作独立授权。 */
@Component
public final class PlatformDictionaryDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("id","UUID","platform_dictionary.id，平台字典主键"),
                field("code","TEXT","platform_dictionary.code，平台内永久唯一的字典编码"),
                field("name","TEXT","platform_dictionary.name，平台默认显示名称"),
                field("description","TEXT","platform_dictionary.description，平台字典说明"),
                field("status","TEXT","platform_dictionary.status，平台字典状态"),
                field("sortOrder","INTEGER","platform_dictionary.sort_order，显示顺序，范围 0 至 9999"),
                field("version","LONG","platform_dictionary.version，并发更新版本"),
                field("audit.createdBy","UUID","platform_dictionary.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","platform_dictionary.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","platform_dictionary.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","platform_dictionary.updated_at，数据库 UTC 修改时间"),
                field("item.id","UUID","platform_dictionary_item.id，平台字典项主键"),
                field("item.dictionaryId","UUID","platform_dictionary_item.dictionary_id，所属平台字典主键"),
                field("item.parentId","UUID","platform_dictionary_item.parent_id，同一字典的上级项主键，顶层为空"),
                field("item.code","TEXT","platform_dictionary_item.code，字典内永久唯一的项编码"),
                field("item.value","TEXT","platform_dictionary_item.item_value，写入业务记录的稳定值"),
                field("item.name","TEXT","platform_dictionary_item.name，平台默认显示名称"),
                field("item.description","TEXT","platform_dictionary_item.description，平台字典项说明"),
                field("item.status","TEXT","platform_dictionary_item.status，平台字典项状态"),
                field("item.sortOrder","INTEGER","platform_dictionary_item.sort_order，显示顺序，范围 0 至 9999"),
                field("item.version","LONG","platform_dictionary_item.version，并发更新版本"),
                field("item.audit.createdBy","UUID","platform_dictionary_item.created_by，可信创建账号，历史未知保留空值"),
                field("item.audit.createdAt","TIMESTAMP","platform_dictionary_item.created_at，数据库 UTC 创建时间"),
                field("item.audit.updatedBy","UUID","platform_dictionary_item.updated_by，可信修改账号，历史未知保留空值"),
                field("item.audit.updatedAt","TIMESTAMP","platform_dictionary_item.updated_at，数据库 UTC 修改时间"),
                field("history.id","UUID","platform_dictionary_status_history.id，状态历史主键"),
                field("history.dictionaryId","UUID","platform_dictionary_status_history.dictionary_id，共享字典主键"),
                field("history.itemId","UUID","platform_dictionary_status_history.item_id，基础项主键，为空表示字典本身"),
                field("history.before","TEXT","platform_dictionary_status_history.old_status，变化前状态"),
                field("history.after","TEXT","platform_dictionary_status_history.new_status，变化后状态"),
                field("history.version","LONG","platform_dictionary_status_history.result_version，变化后的并发版本"),
                field("history.actor","UUID","platform_dictionary_status_history.created_by，可信创建账号，历史未知保留空值"),
                field("history.at","TIMESTAMP","platform_dictionary_status_history.created_at，数据库 UTC 创建时间"),
                field("history.audit.updatedBy","UUID","platform_dictionary_status_history.updated_by，可信修改账号，历史未知保留空值"),
                field("history.audit.updatedAt","TIMESTAMP","platform_dictionary_status_history.updated_at，数据库 UTC 修改时间")));
        for(String prefix:List.of("","item.")){
            String table=prefix.isEmpty()?"platform_dictionary":"platform_dictionary_item";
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
        fields.put("enabled",new ObjectFieldModel.Field("BOOLEAN","setStatus 请求目标状态，由平台字典用例映射至 platform_dictionary.status"));
        fields.put("item.enabled",new ObjectFieldModel.Field("BOOLEAN","setItemStatus 请求目标状态，由用例映射至 platform_dictionary_item.status"));
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"items",new ObjectFieldModel.Access(items,Set.of()),
                "create",new ObjectFieldModel.Access(dictionary,create),"createItem",new ObjectFieldModel.Access(item,createItem),
                "setStatus",new ObjectFieldModel.Access(Set.of(),Set.of("enabled","version")),
                "setItemStatus",new ObjectFieldModel.Access(Set.of(),Set.of("item.enabled","item.version")),
                "renameItem",new ObjectFieldModel.Access(Set.of(),Set.of("item.name","item.version")),
                "readStatusHistory",new ObjectFieldModel.Access(Set.of("history.before","history.after","history.version","history.actor","history.at"),Set.of())));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** @return 与平台 BFF 真实查询对应的对象和主从资源 */
    @Override public Descriptor descriptor() {
        var access = new DataAccess("PLATFORM", List.of(
            new DataResource("platform.dictionary", "", "共享字典", "Shared dictionaries", List.of()),
            new DataResource("platform.dictionary.item", "platform.dictionary", "基础字典项", "Base dictionary items", List.of())),
            Map.of());
        return new Descriptor("PlatformDictionary", "共享业务字典", "Shared business dictionaries", "configuration",
            5, Category.CONFIGURATION, List.of(), List.of(
                operation("list", "查询共享字典", "Read shared dictionaries", "GET", "", "read"),
                operation("items", "查询基础字典项", "Read base dictionary items", "GET", "/{id}/items", "read"),
                operation("create", "新增共享字典", "Create shared dictionary", "POST", "", "create"),
                operation("createItem", "新增基础项", "Create base dictionary item", "POST", "/{id}/items", "item_create"),
                operation("setStatus", "启停共享字典", "Change shared dictionary state", "PUT", "/{id}/status", "set_status"),
                operation("setItemStatus", "启停基础项", "Change base item state", "PUT", "/{id}/items/{itemId}/status", "set_status"),
                operation("readStatusHistory", "查看启停历史", "Read status history", "GET", "/{id}/status-history", "read"),
                operation("renameItem", "修改基础项默认名称", "Rename base dictionary item",
                    "PUT", "/{id}/items/{itemId}/name", "item_update")), access);
    }

    private static Operation operation(String code, String zh, String en, String method, String suffix, String action) {
        return DedicatedOperations.operation("PlatformDictionary", code, zh, en, "platform.dictionary:" + action,
            new PageOperation("platform/dictionaries", "/platform/dictionaries", zh, en, method,
                "/bff/platform/dictionaries" + suffix));
    }
}
