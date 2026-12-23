package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjectCapabilities;
import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.contracts.operation.OperationBinding;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.http.converter.*;
import org.springframework.web.context.request.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 为显式登记的端点在 DTO 绑定前核对原始 JSON 键，并保留精确小数；其他端点沿用其原转换器。 */
@Configuration(proxyBeanMethods=false)
public class OperationFieldHttpConfiguration implements WebMvcConfigurer, SmartInitializingSingleton {
    private final ObjectProvider<BusinessObjects.Provider> providers;
    private final JsonMapper json;
    private final ObjectProvider<org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping> mappings;
    private volatile Map<String,ObjectFieldRoutes.Route> routes=Map.of();

    /** @param providers 延迟装配的唯一业务 Provider @param json 应用实际 JSON 模块及解析约束 */
    public OperationFieldHttpConfiguration(ObjectProvider<BusinessObjects.Provider> providers,JsonMapper json,
            @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping") ObjectProvider<org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping> mappings){
        this.providers=providers;this.json=json;this.mappings=mappings;
    }
    @Override public void afterSingletonsInstantiated(){
        Map<String,ObjectFieldRoutes.Route> all=new HashMap<>();
        Set<String> owners=new HashSet<>(), expected=new HashSet<>();
        providers.orderedStream().filter(ObjectFieldRoutes.Provider.class::isInstance).map(ObjectFieldRoutes.Provider.class::cast).forEach(source->{
            var data=source.fieldRoutes();
            if(!data.objectType().equals(source.descriptor().objectType()))throw new IllegalStateException("字段来源对象不一致");
            owners.add(data.objectType());
            data.routes().forEach((method,route)->{
                String key=data.objectType()+"."+route.operation()+"@"+method;
                if(method.contains("#"))expected.add(key);
                if(all.putIfAbsent(key,route)!=null)throw new IllegalStateException("字段端点重复："+key);
            });
            // 已接入 ObjectFieldRoutes 的命令提供者必须在启动期登记全部 command:<op> 字段约束，防止运行期空指针。
            for(String commandOp : BusinessObjectCapabilities.commandOperations(source)){
                if(!data.routes().containsKey("command:"+commandOp)){
                    throw new IllegalStateException("缺少公共命令字段声明："+data.objectType()+".command:"+commandOp);
                }
            }
        });
        Set<String> found=new HashSet<>();
        mappings.getObject().getHandlerMethods().values().forEach(handler->{
            var method=handler.getMethod();var binding=method.getAnnotation(OperationBinding.class);
            if(binding==null)return;
            String id=binding.id().split("@",2)[0];
            int separator=id.indexOf('.');
            if(separator<0 || !owners.contains(id.substring(0,separator)))return;
            String key=id+"@"+method.getDeclaringClass().getName()+"#"+method.getName();
            if(!all.containsKey(key))throw new IllegalStateException("缺少实际端点的字段声明："+key);
            found.add(key);
        });
        if(!found.equals(expected)){expected.removeAll(found);throw new IllegalStateException("字段声明未匹配真实端点："+expected);}
        routes=Map.copyOf(all);
    }

    ObjectFieldRoutes.Route route(java.lang.reflect.Method method){
        if(method==null)return null;
        var binding=method.getAnnotation(OperationBinding.class);
        if(binding==null)return null;
        String id=binding.id().split("@",2)[0];
        return routes.get(id+"@"+method.getDeclaringClass().getName()+"#"+method.getName());
    }
    private ObjectFieldRoutes.Route current(){
        if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                &&attributes.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod handler)
            return route(handler.getMethod());
        return null;
    }
    /** 通过 Spring 7 标准构建器在默认 JSON 转换器前注册字段校验输入转换器，避免已弃用的 extendMessageConverters。 */
    @Override public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder){
        builder.configureMessageConvertersList(converters -> converters.add(0,new Input()));
    }

    /** 入参精确浮点解析只作用于登记的 JSON 入参；转换失败拒绝请求，不读写业务数据或记录原文。 */
    private final class Input implements GenericHttpMessageConverter<Object> {
        @Override public boolean canRead(Type type,Class<?> context,MediaType media){
            return current()!=null && media!=null && ("json".equals(media.getSubtype()) || media.getSubtype().endsWith("+json"));
        }
        @Override public boolean canRead(Class<?> type,MediaType media){return canRead(type,null,media);}
        @Override public Object read(Type type,Class<?> context,HttpInputMessage message)throws IOException{
            var view=Objects.requireNonNull(current());
            try{
                Object body=json.readerFor(Object.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(message.getBody());
                if(!view.accepts(body))throw new HttpMessageNotReadableException("业务字段超出操作声明",message);
                return json.convertValue(body,json.getTypeFactory().constructType(type));
            }catch(tools.jackson.core.JacksonException|IllegalArgumentException error){
                throw new HttpMessageNotReadableException("业务请求类型或字段无效",message);
            }
        }
        @Override public Object read(Class<?> type,HttpInputMessage message)throws IOException{return read(type,null,message);}
        @Override public List<MediaType> getSupportedMediaTypes(){return List.of(MediaType.APPLICATION_JSON);}
        @Override public boolean canWrite(Type type,Class<?> actual,MediaType media){return false;}
        @Override public boolean canWrite(Class<?> actual,MediaType media){return false;}
        @Override public void write(Object value,MediaType type,HttpOutputMessage out){throw new UnsupportedOperationException();}
        @Override public void write(Object value,Type declared,MediaType type,HttpOutputMessage out){throw new UnsupportedOperationException();}
    }
}
