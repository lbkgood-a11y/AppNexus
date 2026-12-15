package com.appnexus.masterdata.adapter.web.product;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** 商品配置端点按所属 Provider 检查原始 JSON，再绑定既有用例 DTO；读取在原用例授权后投影。 */
final class CatalogFieldProjection {
    private final ObjectFieldModel model;
    private final JsonMapper json;
    CatalogFieldProjection(ObjectFieldModel model,JsonMapper json){this.model=model;this.json=json;}

    <T> T input(String operation,Map<String,Object> raw,String prefix,Class<T> type){
        return input(operation,raw,prefix,Set.of(),type);
    }
    /** 混合请求中，外层版本可引用主记录字段，其他字段归配置或明细资源。 */
    <T> T input(String operation,Map<String,Object> raw,String prefix,Set<String> rootKeys,Class<T> type){
        var access=model.operations().get(operation);
        Map<String,Object> nested=new LinkedHashMap<>(raw),root=new LinkedHashMap<>();
        for(String key:rootKeys)if(nested.containsKey(key))root.put(key,nested.remove(key));
        if(!access.accepts(nested,prefix)||!access.accepts(root,""))throw invalid();
        try{return json.convertValue(raw,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw invalid();}
    }
    Map<String,Object> row(String operation,Object value,String prefix){
        return model.operations().get(operation).project(json.convertValue(value,Map.class),prefix);
    }
    List<Map<String,Object>> rows(String operation,List<?> items,String prefix){
        return items.stream().map(value->row(operation,value,prefix)).toList();
    }
    Map<String,Object> page(String operation,List<?> items,long total,String prefix){
        return Map.of("rows",rows(operation,items,prefix),"total",total);
    }
    /** 允许原 HTTP 的个别根键使用历史别名；校验后仍由原 DTO 按原键绑定。 */
    <T> T aliasedInput(String operation,Map<String,Object> raw,Map<String,String> aliases,Class<T> type){
        var logical=new LinkedHashMap<String,Object>();
        for(var entry:raw.entrySet()){
            if(aliases.containsValue(entry.getKey())||logical.containsKey(aliases.getOrDefault(entry.getKey(),entry.getKey())))throw invalid();
            logical.put(aliases.getOrDefault(entry.getKey(),entry.getKey()),entry.getValue());
        }
        if(!model.operations().get(operation).accepts(logical,""))throw invalid();
        try{return json.convertValue(raw,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw invalid();}
    }
    Map<String,Object> aliasedRow(String operation,Object value,String prefix,Map<String,String> aliases){
        Map<?,?> wire=json.convertValue(value,Map.class);
        var canonical=new LinkedHashMap<String,Object>();
        wire.forEach((key,item)->canonical.put(aliases.getOrDefault((String)key,(String)key),item));
        var projected=model.operations().get(operation).project(canonical,prefix);
        var result=new LinkedHashMap<String,Object>();
        wire.keySet().forEach(key->{
            String logical=aliases.getOrDefault((String)key,(String)key);
            if(projected.containsKey(logical))result.put((String)key,projected.get(logical));
        });
        return result;
    }
    long version(String operation,Map<String,String> query,String prefix){
        var fields=new LinkedHashMap<>(query);
        fields.remove("_csrf");
        if(!model.operations().get(operation).accepts(fields,prefix))throw invalid();
        try{return Long.parseLong(fields.get("version"));}catch(NumberFormatException error){throw invalid();}
    }
    private static Rejection invalid(){return new Rejection(400,"PRODUCT_INPUT_INVALID");}
}
