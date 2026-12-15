package com.appnexus.platform.managementapi.administration;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Map;

/**
 * 管理用例一次性回执；仅序列化操作投影，日志和诊断文本不包含凭证。
 * @param body 服务端按操作选取的字段，由调用入口设置 no-store
 */
public record SensitiveResponse(@JsonValue Map<String,Object> body) {
    public SensitiveResponse {body=Map.copyOf(body);}
    @Override public String toString(){return "SensitiveResponse[redacted]";}
}
