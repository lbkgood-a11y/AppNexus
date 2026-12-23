package com.appnexus.platform;

import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 在既有字段脱敏和审计/名称增强之后，按当前真实处理方法的唯一声明过滤最终 JSON。 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
public final class OperationFieldResponseAdvice implements ResponseBodyAdvice<Object> {
    private final OperationFieldHttpConfiguration configuration;
    private final JsonMapper json;
    /** @param configuration 已装配的端点索引 @param json 宿主序列化设置；中间数值保留精确小数 */
    public OperationFieldResponseAdvice(OperationFieldHttpConfiguration configuration,JsonMapper json){
        this.configuration=configuration;
        this.json=json.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    }
    @Override public boolean supports(MethodParameter method,Class<? extends HttpMessageConverter<?>> converter){
        return configuration.route(method.getMethod())!=null;
    }
    @Override public Object beforeBodyWrite(Object body,MethodParameter method,MediaType media,Class<? extends HttpMessageConverter<?>> converter,
            ServerHttpRequest request,ServerHttpResponse response){
        if(body==null || body instanceof byte[] || body instanceof org.springframework.core.io.Resource
                || body instanceof org.springframework.http.ProblemDetail
                || response instanceof ServletServerHttpResponse servlet && servlet.getServletResponse().getStatus()>=400)return body;
        String variant = request instanceof ServletServerHttpRequest servlet
                && servlet.getServletRequest().getAttribute(ObjectFieldRoutes.RESPONSE_VARIANT_ATTRIBUTE) instanceof String name
                ? name : null;
        var projected=configuration.route(method.getMethod()).projectVariant(variant,json.convertValue(body,Object.class));
        // 已选择的泛型 DTO 序列化器不能再把字段映射强制当作原记录；JSON 树按已投影的实际结构输出。
        return body instanceof String && converter==org.springframework.http.converter.StringHttpMessageConverter.class
                ? projected : json.valueToTree(projected);
    }
}
