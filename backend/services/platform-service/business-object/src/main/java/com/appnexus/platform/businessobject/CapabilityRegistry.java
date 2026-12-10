package com.appnexus.platform.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Descriptor;
import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import java.util.List;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/** 代码注册的专业能力目录。只读取实际装配和现有 Provider，不复制专业配置，不提供反射执行。 */
public final class CapabilityRegistry {
    /**
     * 由可信组合根注册，允许没有业务对象引用的能力独立存在。
     * @param code 稳定大写能力码
     * @param version 正整数契约版本
     * @param owner 维护模块编码
     * @param nameZh 中文名称
     * @param nameEn 英文名称
     * @param installed 专业端口装配探测，不产生业务副作用，不代表所有实例健康
     * @param retired 已退役版本禁止仍被声明引用
     */
    public record Definition(String code,int version,String owner,String nameZh,String nameEn,
                             BooleanSupplier installed,boolean retired){
        /** 禁止以 URL、任意地址和缺省版本登记。 */
        public Definition {
            if(code==null||!code.matches("[A-Z][A-Z0-9_]{1,63}")||version<1||owner==null||owner.isBlank()
                    ||nameZh==null||nameZh.isBlank()||nameEn==null||nameEn.isBlank()||installed==null)
                throw new IllegalArgumentException("INVALID_CAPABILITY_DEFINITION");
        }
    }

    /** 可见操作引用不携带条件、业务事实、账号或其他租户配置。 */
    public record Reference(String type,int version,String operation,String contract,int contractVersion){}
    /** 只读公开投影，端口装配、业务健康和实际授权互不替代。 */
    public record Entry(String code,int version,String owner,String nameZh,String nameEn,String state,List<Reference> references){}
    private final List<Definition> definitions;
    private final BusinessObjectManagement objects;

    /**
     * @param objects 原对象目录的授权入口
     * @param providers 全部受信对象声明，退役检查不能受当前用户可见范围影响
     * @param registrations 组合根提供的独立定义
     */
    public CapabilityRegistry(BusinessObjectManagement objects,List<Provider> providers,List<Definition> registrations){
        this.objects=java.util.Objects.requireNonNull(objects);
        var index=new TreeMap<String,Definition>();
        var descriptors=providers.stream().map(Provider::descriptor).toList();
        for(var definition:registrations){
            if(index.putIfAbsent(definition.code()+"@"+definition.version(),definition)!=null)
                throw new IllegalStateException("DUPLICATE_CAPABILITY_VERSION");
            if(definition.retired()&&!references(definition.code(),descriptors).isEmpty())
                throw new IllegalStateException("CAPABILITY_STILL_REFERENCED");
        }
        for(var code:List.of("WORKFLOW","PRINT","CODING")){
            if(!references(code,descriptors).isEmpty()&&!index.containsKey(code+"@1"))
                throw new IllegalStateException("REFERENCED_CAPABILITY_MISSING");
        }
        definitions=List.copyOf(index.values());
    }

    /** @return 当前管理域允许读取的引用，平台不借此读取租户实例 */
    public List<Entry> list(Context context,boolean platform){
        var visible=objects.catalog(context,platform).stream().map(row->(Descriptor)row.get("descriptor")).toList();
        return definitions.stream().filter(d->platform||!d.retired()).map(d->{
            var refs=references(d.code(),visible);
            String state;
            try{state=d.retired()?"RETIRED":d.installed().getAsBoolean()?"INSTALLED":"UNAVAILABLE";}
            catch(RuntimeException unavailable){state="UNKNOWN";}
            return new Entry(d.code(),d.version(),d.owner(),d.nameZh(),d.nameEn(),state,refs);
        }).filter(row->platform||!row.references().isEmpty()).toList();
    }

    private static List<Reference> references(String code,List<Descriptor> descriptors){
        var result=new java.util.ArrayList<Reference>();
        for(var d:descriptors){
            for(var op:d.operations()){
                for(var cap:op.interaction().capabilities())if(cap.service().name().equals(code))
                    result.add(new Reference(d.objectType(),d.version(),op.operationId(),cap.reference(),op.interaction().version()));
                if("CODING".equals(code))for(var field:d.codingFields())if(field.operationCode().equals(op.operationCode()))
                    result.add(new Reference(d.objectType(),d.version(),op.operationId(),field.field(),op.interaction().version()));
            }
        }
        return List.copyOf(result);
    }
}
