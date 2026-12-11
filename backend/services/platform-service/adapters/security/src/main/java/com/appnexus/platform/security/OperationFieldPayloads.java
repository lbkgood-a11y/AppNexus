package com.appnexus.platform.security;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/**
 * HTTP 适配器对唯一 Provider 字段声明的绑定。写入用原始键做检查，读取使用业务授权后的结果。
 * @param model 原业务对象提交的完整字段模型
 * @param json 应用实际使用的请求与响应映射器
 */
public record OperationFieldPayloads(ObjectFieldModel model,JsonMapper json) {
    /**
     * @param operation 对象内的操作编码
     * @param body 原始业务请求，保留 JSON 中多余的键，以免 DTO 忽略后失去拒绝依据
     * @param prefix 子资源的逻辑路径，根记录传空串
     * @param type 原请求 DTO 类型
     * @return 已经过字段上限约束的业务输入
     * @throws IllegalArgumentException 字段越界或无法绑定既有类型
     */
    public <T> T bind(String operation,Map<String,Object> body,String prefix,Class<T> type) {
        if (!model.operations().get(operation).accepts(body,prefix)) throw new IllegalArgumentException("请求字段不在操作声明中");
        try{return json.convertValue(body,type);}
        catch(tools.jackson.core.JacksonException failure){throw new IllegalArgumentException("业务字段类型无效",failure);}
    }

    /** @param operation 对象内操作 @param value 已授权结果 @param prefix 稳定逻辑前缀 @return 允许返回的键和值 */
    public Map<String,Object> row(String operation,Object value,String prefix) {
        return model.operations().get(operation).project(json.convertValue(value,Map.class),prefix);
    }

    /** @param operation 对象内操作 @param values 原用例已限定的数据集合 @param prefix 稳定逻辑前缀 @return 逐记录投影 */
    public List<Map<String,Object>> rows(String operation,List<?> values,String prefix) {
        return values.stream().map(value->row(operation,value,prefix)).toList();
    }

    /** @param operation 对象内操作 @param query 请求参数 @param prefix 子资源路径 @return 经过字段约束的并发版本 */
    public long version(String operation,Map<String,String> query,String prefix) {
        var fields=new LinkedHashMap<>(query);
        fields.remove("_csrf");
        if(!model.operations().get(operation).accepts(fields,prefix))throw new IllegalArgumentException("非法版本操作参数");
        return Long.parseLong(fields.get("version"));
    }
}
