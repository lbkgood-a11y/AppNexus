package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.printing.PrintRejection;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** 打印 HTTP 和公共命令共用原 Provider 字段上限；打印 DSL、文档与设备 JSON 继续由原用例的内容契约校验。 */
final class PrintFieldProjection {
    final ObjectFieldModel model;
    private final Map<String,String> resultAliases;
    private final Set<String> jsonFields;

    PrintFieldProjection(ObjectFieldModel model,Map<String,String> resultAliases,Set<String> jsonFields){
        this.model=model;
        this.resultAliases=Map.copyOf(resultAliases);
        this.jsonFields=Set.copyOf(jsonFields);
        if(!model.fields().keySet().containsAll(jsonFields))throw new IllegalArgumentException("打印内容缺少字段来源");
    }

    /** 先检查原始顶层字段。指定 JSON 字段的正文由打印服务按固定模板或租户冻结契约在写入前校验。 */
    void check(String operation,Map<String,?> input){
        var access=model.operations().get(operation);
        var shape=new LinkedHashMap<String,Object>();shape.putAll(input);
        for(String field:jsonFields)if(shape.containsKey(field))shape.put(field,null);
        if(!access.accepts(shape,""))throw new PrintRejection("PRINT_INPUT_INVALID",400);
    }
    <T> T bind(String operation,Map<String,Object> raw,Class<T> type,JsonMapper json){
        check(operation,raw);
        try{return json.convertValue(raw,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw new PrintRejection("PRINT_INPUT_INVALID",400);}
    }

    /** 保留已发布 SQL 投影的下划线键。复合正文必须是显式登记的打印契约值。 */
    Map<String,Object> row(String operation,Map<?,?> data,String prefix){
        var access=model.operations().get(operation);
        var result=new LinkedHashMap<String,Object>();
        data.forEach((raw,value)->{
            if(!(raw instanceof String name))return;
            String path=prefix+resultAliases.getOrDefault(name,name);
            if(!access.readable().contains(path))return;
            boolean structured=value instanceof Map<?,?> || value instanceof Collection<?> items
                    && items.stream().anyMatch(item -> item instanceof Map<?,?> || item instanceof Collection<?>)
                    || value instanceof tools.jackson.databind.JsonNode json && (json.isArray() || json.isObject());
            if(structured && !jsonFields.contains(path))throw new IllegalStateException("打印结果缺少内容契约");
            result.put(name,value);
        });
        return result;
    }

    List<Map<String,Object>> rows(String operation,List<? extends Map<?,?>> data,String prefix){
        return data.stream().map(row->row(operation,row,prefix)).toList();
    }

    Map<String,String> aliases(){return resultAliases;}
    void requireRead(String operation,String path){
        if(!model.operations().get(operation).readable().contains(path))throw new PrintRejection("PRINT_ACCESS_DENIED",403);
    }
    static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
}
