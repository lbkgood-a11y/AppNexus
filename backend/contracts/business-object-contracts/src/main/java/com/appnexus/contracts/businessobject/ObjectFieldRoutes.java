package com.appnexus.contracts.businessobject;

import java.io.InputStream;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/**
 * 原 Provider 的字段来源和端点投影。多个入口可引用同一逻辑字段，各入口仍只暴露其自身视图。
 * 内置 XML 随所属对象发布，加载时验证全部引用，不接受外部文件、请求路径或网络实体。
 */
public final class ObjectFieldRoutes {
    /**
     * 多态端点返回变体在请求上下文中的标准属性键。
     * <p>同一处理方法按查询参数返回多种固定响应结构时，仅需将已声明的变体名写入本请求属性，
     * 由平台响应投影切面按 {@link Route#projectVariant(String, Object)} 自动执行字段过滤，
     * 避免控制器手写字段投影或干扰审计/名称增强切面。
     */
    public static final String RESPONSE_VARIANT_ATTRIBUTE = ObjectFieldRoutes.class.getName() + ".responseVariant";

    /** 提供方只加载本业务模块持有的一份字段声明。 */
    public interface Provider extends BusinessObjects.Provider {
        /** @return 对象的唯一字段模型和实际端点视图 */
        ObjectFieldRoutes fieldRoutes();
        @Override default Optional<ObjectFieldModel> fieldModel(){return Optional.of(fieldRoutes().model());}
    }

    /**
     * @param operation 对象内操作编码
     * @param input 原始请求 JSON 允许的路径；只在已声明的业务体上绑定
     * @param output 默认返回视图在行范围、字段保护和名称解析后的最终可读路径
     * @param variants 多态端点的命名返回视图映射，缺省为空映射
     */
    public record Route(String operation,ObjectFieldModel.Access input,ObjectFieldModel.Access output,
                        Map<String,ObjectFieldModel.Access> variants) {
        /** 单一返回形状端点的标准构造入口。 */
        public Route(String operation,ObjectFieldModel.Access input,ObjectFieldModel.Access output){
            this(operation,input,output,Map.of());
        }
        public Route {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(input);
            Objects.requireNonNull(output);
            variants=Map.copyOf(variants);
        }
        /** @param raw 原始 JSON @return 根对象及全部明细是否被本入口允许 */
        public boolean accepts(Object raw){
            if(raw instanceof Map<?,?> row)return input.accepts(row,"");
            if(raw instanceof List<?> rows)return rows.stream().allMatch(entry->entry instanceof Map<?,?> row && input.accepts(row,""));
            return raw==null || input.writable().contains("$");
        }
        /** @param raw 已授权的 JSON 兼容返回值 @return 默认返回视图的最终投影 */
        public Object project(Object raw){
            return projectAccess(output,raw);
        }
        /**
         * 按已声明的多态返回变体执行最终字段投影；变体为空时退回默认视图，未声明变体拒绝输出。
         * @param variant 多态返回变体名，可为空
         * @param raw 已授权的 JSON 兼容返回值
         * @return 对应变体的最终投影结果
         */
        public Object projectVariant(String variant,Object raw){
            if(variant==null||variant.isBlank())return project(raw);
            var selected=variants.get(variant);
            if(selected==null)throw new IllegalStateException("未声明端点返回变体："+variant);
            return projectAccess(selected,raw);
        }
        private static Object projectAccess(ObjectFieldModel.Access access,Object raw){
            if(raw==null)return null;
            if(raw instanceof Map<?,?> row)return access.project(row,"");
            if(raw instanceof List<?> rows)return rows.stream().map(item->projectAccess(access,item)).toList();
            if(access.readable().contains("$"))return raw;
            throw new IllegalStateException("标量结果未在端点字段中声明");
        }
    }

    private final String objectType;
    private final ObjectFieldModel model;
    private final Map<String,Route> routes;

    private ObjectFieldRoutes(String objectType,ObjectFieldModel model,Map<String,Route> routes){
        this.objectType=objectType;this.model=model;this.routes=Map.copyOf(routes);
    }
    /** @return 唯一对象类型 */
    public String objectType(){return objectType;}
    /** @return 字段来源和每个操作的完整上限 */
    public ObjectFieldModel model(){return model;}
    /** @return 固定处理方法和内部执行端口的局部视图 */
    public Map<String,Route> routes(){return routes;}

    /**
     * 按条件装配裁剪当前未启用的操作及其处理路由，避免同一对象重复维护多份字段清单。
     * @param excluded 当前环境未装配的操作编码集合，不得为空引用
     * @return 剔除指定操作后的不可变字段路由副本
     */
    public ObjectFieldRoutes withoutOperations(Set<String> excluded){
        if(excluded==null||excluded.isEmpty())return this;
        var keptOperations=new LinkedHashMap<>(model.operations());
        excluded.forEach(keptOperations::remove);
        var keptRoutes=new LinkedHashMap<String,Route>();
        routes.forEach((handler,route)->{if(!excluded.contains(route.operation()))keptRoutes.put(handler,route);});
        return new ObjectFieldRoutes(objectType,new ObjectFieldModel(model.fields(),keptOperations),keptRoutes);
    }

    /**
     * 为由代码元数据共享驱动的对象构建不可变字段路由；对象编码、模型及路由均须有效且非空。
     * @param objectType 已发布对象标识
     * @param model 对象的唯一字段来源与操作上下界模型
     * @param routes 真实端点处理器到输入/输出及多态变体视图的映射
     * @return 不可变的字段路由契约实例
     */
    public static ObjectFieldRoutes of(String objectType,ObjectFieldModel model,Map<String,Route> routes){
        if(objectType==null||!objectType.matches("[A-Za-z][A-Za-z0-9_]*"))throw new IllegalArgumentException("对象编码无效");
        Objects.requireNonNull(model,"字段模型必填");
        Objects.requireNonNull(routes,"字段路由必填");
        return new ObjectFieldRoutes(objectType,model,routes);
    }

    /**
     * @param owner 所属 Provider 类，资源必须位于同一类路径包
     * @param objectType 已发布对象标识，仅允许稳定编码
     * @return 已核对字段唯一性和路由引用的不可变实例
     * @throws IllegalStateException 声明缺失、重复或有悬空引用，阻止装配
     */
    public static ObjectFieldRoutes load(Class<?> owner,String objectType){
        if(!objectType.matches("[A-Za-z][A-Za-z0-9_]*"))throw new IllegalArgumentException("对象编码无效");
        try(InputStream input=owner.getResourceAsStream(objectType+".fields.xml")){
            if(input==null)throw new IllegalStateException("缺少对象字段声明："+objectType);
            var factory=DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
            factory.setXIncludeAware(false);
            var root=factory.newDocumentBuilder().parse(input).getDocumentElement();
            if(!root.getTagName().equals("object")||!objectType.equals(attr(root,"type")))throw new IllegalArgumentException("对象归属不符");
            Map<String,ObjectFieldModel.Field> fields=new LinkedHashMap<>();
            Map<String,Map<String,String>> views=new LinkedHashMap<>();
            views.put("",Map.of());
            Map<String,Route> routes=new LinkedHashMap<>();
            Map<String,Set<String>> reads=new LinkedHashMap<>(),writes=new LinkedHashMap<>();
            for(Element entry:children(root)){
                switch(entry.getTagName()){
                    case "field" -> unique(fields,attr(entry,"key"),new ObjectFieldModel.Field(attr(entry,"type"),attr(entry,"source")));
                    case "view" -> {
                        Map<String,String> bindings=new LinkedHashMap<>();
                        for(Element bind:children(entry)){
                            if(!"bind".equals(bind.getTagName()))throw new IllegalArgumentException("非法字段引用");
                            String field=attr(bind,"field");
                            if(!fields.containsKey(field))throw new IllegalArgumentException("未登记字段："+field);
                            unique(bindings,attr(bind,"path"),field);
                        }
                        unique(views,attr(entry,"name"),Map.copyOf(bindings));
                    }
                    case "route" -> {
                        String operation=attr(entry,"operation");
                        var in=Objects.requireNonNull(views.get(entry.getAttribute("input")),"请求视图缺失");
                        var out=Objects.requireNonNull(views.get(entry.getAttribute("output")),"返回视图缺失");
                        reads.computeIfAbsent(operation,k->new LinkedHashSet<>()).addAll(out.values());
                        writes.computeIfAbsent(operation,k->new LinkedHashSet<>()).addAll(in.values());
                        Map<String,ObjectFieldModel.Access> variants=new LinkedHashMap<>();
                        for(Element child:children(entry)){
                            if(!"variant".equals(child.getTagName()))throw new IllegalArgumentException("非法路由子项："+child.getTagName());
                            String variantName=attr(child,"name");
                            var variantOut=Objects.requireNonNull(views.get(attr(child,"output")),"变体返回视图缺失");
                            reads.computeIfAbsent(operation,k->new LinkedHashSet<>()).addAll(variantOut.values());
                            unique(variants,variantName,new ObjectFieldModel.Access(variantOut.keySet(),Set.of()));
                        }
                        unique(routes,attr(entry,"handler"),new Route(operation,new ObjectFieldModel.Access(Set.of(),in.keySet()),
                                new ObjectFieldModel.Access(out.keySet(),Set.of()),variants));
                    }
                    default -> throw new IllegalArgumentException("非法字段声明项："+entry.getTagName());
                }
            }
            var operations=new LinkedHashMap<String,ObjectFieldModel.Access>();
            reads.forEach((code,keys)->operations.put(code,new ObjectFieldModel.Access(keys,writes.get(code))));
            return new ObjectFieldRoutes(objectType,new ObjectFieldModel(fields,operations),routes);
        }catch(Exception error){throw new IllegalStateException("对象字段契约无法加载："+objectType,error);}
    }
    private static String attr(Element entry,String key){
        String value=entry.getAttribute(key);if(value.isBlank())throw new IllegalArgumentException("缺少声明属性："+key);return value;}
    private static <T> void unique(Map<String,T> values,String key,T value){
        if(values.putIfAbsent(key,value)!=null)throw new IllegalArgumentException("重复字段或路由："+key);}
    private static List<Element> children(Element root){
        List<Element> elements=new ArrayList<>();
        for(var node=root.getFirstChild();node!=null;node=node.getNextSibling())if(node instanceof Element element)elements.add(element);
        return elements;
    }
}
