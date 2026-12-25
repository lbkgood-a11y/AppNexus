package com.appnexus.platform.persistence.platformscope;

import com.appnexus.platform.authorization.*;
import java.lang.reflect.Array;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 通用字段投影执行器；同一次只读 HTTP 请求内按主体+资源安全复用策略（不跨请求缓存），合并直接角色与用户组角色限制，不修改原 DTO。 */
@Service
public final class MyBatisFieldProtection implements FieldProtection,DataAccessDeclaration.Executor {
    private static final String REQUEST_CACHE_ATTR = MyBatisFieldProtection.class.getName() + ".requestRestrictions";
    private final FieldProtectionMapper mapper;
    private final DataAccessCatalog catalog;
    private final ScopedWriteGate sqlGate;
    private final TransactionTemplate readTransaction;
    private record Binding(PermissionCatalog.ScopeType scope,DataAccessDeclaration.Resource resource) {}
    private final Map<Class<?>,Binding> bindings;
    /** 单测及无事务依赖的精简构造函数。 */
    public MyBatisFieldProtection(FieldProtectionMapper mapper,DataAccessCatalog catalog){
        this(mapper, catalog, null, null);
    }
    /**
     * 自动投影绑定来自统一对象声明；启动时校验真实 record 及字段类型（文本或数值敏感列），失配禁止服务启动。
     * @param mapper 有效角色策略查询；数据库异常必须向上传播，不能回退原文
     * @param catalog 只读代码目录，不接受客户端传入类名或字段路径
     * @param sqlGateProvider 延迟解析的服务读许可门禁，用于读取用户组继承字段限制
     * @param txProvider 延迟解析的事务管理器，确保在 HTTP ResponseAdvice 阶段也能在只读事务内读取用户组限制
     */
    @Autowired
    public MyBatisFieldProtection(FieldProtectionMapper mapper,DataAccessCatalog catalog,
                                  ObjectProvider<ScopedWriteGate> sqlGateProvider,
                                  ObjectProvider<PlatformTransactionManager> txProvider){
        this.mapper=mapper;this.catalog=catalog;
        this.sqlGate = sqlGateProvider == null ? null : sqlGateProvider.getIfAvailable();
        var tx = txProvider == null ? null : txProvider.getIfAvailable();
        if (tx != null) {
            var template = new TransactionTemplate(tx);
            template.setReadOnly(true);
            this.readTransaction = template;
        } else {
            this.readTransaction = null;
        }
        var result=new HashMap<Class<?>,Binding>();
        for(var scope:PermissionCatalog.ScopeType.values())for(var object:catalog.list(scope))for(var resource:object.resources()){
            if(resource.responseType().isEmpty())continue;
            try{
                var type=Class.forName(resource.responseType(),false,getClass().getClassLoader());
                // 响应类型来自代码中的对象声明，业务模块和平台均可声明自有记录。
                if(!type.isRecord()||!type.getName().startsWith("com.appnexus.")||resource.fields().isEmpty())throw new IllegalStateException("DATA_FIELD_RESPONSE_TYPE_INVALID:"+resource.resource());
                for(var field:resource.fields()){
                    boolean supported = Arrays.stream(type.getRecordComponents()).anyMatch(c ->
                            c.getName().equals(field.field())
                                    && (c.getType() == String.class
                                        || (Number.class.isAssignableFrom(c.getType()) && field.kind() == FieldSecurity.Kind.AMOUNT)));
                    if(!supported)throw new IllegalStateException("DATA_FIELD_RESPONSE_COMPONENT_INVALID:"+resource.resource()+":"+field.field());
                }
                if(result.putIfAbsent(type,new Binding(scope,resource))!=null)throw new IllegalStateException("DATA_FIELD_RESPONSE_BINDING_DUPLICATE:"+resource.resource());
            }catch(ClassNotFoundException error){throw new IllegalStateException("DATA_FIELD_RESPONSE_TYPE_MISSING:"+resource.resource(),error);}
        }
        bindings=Map.copyOf(result);
    }
    /** 仅报告已完成类型及字段校验的自动投影资源，不宣称支持业务显式执行器。 */
    @Override public Set<String> enforcedResources(){return bindings.values().stream().map(b->b.resource().resource()).collect(java.util.stream.Collectors.toUnmodifiableSet());}

    @Override @SuppressWarnings("unchecked") public Map<String,FieldSecurity.Mode> restrictions(AccessAuthorization.Subject subject,String resource) {
        if(subject==null||subject.accountId()==null||(subject.tenantId()==null)!=(subject.memberId()==null))throw new SecurityException("Verified field protection subject required");
        // 仅在只读 HTTP 请求（GET/HEAD）生命周期内按主体+资源复用策略，写请求与非 HTTP 调用始终直读权威库，绝不跨请求缓存。
        Map<String,Map<String,FieldSecurity.Mode>> requestCache = null;
        String cacheKey = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var req = attrs.getRequest();
            String method = req.getMethod();
            if ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method)) {
                Object existing = req.getAttribute(REQUEST_CACHE_ATTR);
                if (existing instanceof Map<?, ?> map) {
                    requestCache = (Map<String, Map<String, FieldSecurity.Mode>>) map;
                } else {
                    requestCache = new HashMap<>();
                    req.setAttribute(REQUEST_CACHE_ATTR, requestCache);
                }
                cacheKey = subject.accountId() + "|" + subject.tenantId() + "|" + subject.memberId() + "|" + resource;
                var cached = requestCache.get(cacheKey);
                if (cached != null) return cached;
            }
        }
        var rows=subject.tenantId()==null?mapper.platform(subject.accountId().toString(),resource):mapper.tenant(subject.accountId().toString(),subject.tenantId().toString(),subject.memberId().toString(),resource);
        var result=new HashMap<String,FieldSecurity.Mode>();
        for(var row:rows)result.merge((String)row.get("field_code"),FieldSecurity.Mode.valueOf((String)row.get("display_mode")),FieldSecurity::stricter);
        if (subject.tenantId() != null && sqlGate != null && readTransaction != null) {
            var groupRows = readTransaction.execute(status -> {
                sqlGate.authorizeServiceRead(subject.tenantId(), "access.field:group_read",
                        List.of(subject.accountId().toString(), subject.memberId().toString(), resource), () -> true);
                return mapper.tenantGroupFields(subject.accountId().toString(), subject.tenantId().toString(),
                        subject.memberId().toString(), resource);
            });
            if (groupRows != null) {
                for (var row : groupRows) {
                    result.merge((String) row.get("field_code"), FieldSecurity.Mode.valueOf((String) row.get("display_mode")), FieldSecurity::stricter);
                }
            }
        }
        var immutable = Map.copyOf(result);
        if (requestCache != null && cacheKey != null) {
            requestCache.put(cacheKey, immutable);
        }
        return immutable;
    }

    @Override @SuppressWarnings("unchecked") public <T> T protect(AccessAuthorization.Subject subject,T value){return (T)project(subject,value,new HashMap<>(),0);}
    @Override public Map<String,Object> project(AccessAuthorization.Subject subject,String resource,Map<String,?> values){
        var modes=restrictions(subject,resource);
        var scope=subject.tenantId()==null?PermissionCatalog.ScopeType.PLATFORM:PermissionCatalog.ScopeType.TENANT;
        var result=new LinkedHashMap<String,Object>();
        var declared=catalog.fields(scope).stream().filter(field->field.resource().equals(resource)).toList();
        for(var field:declared){
            if(!values.containsKey(field.field()))continue;
            var mode=modes.get(field.field());Object value=values.get(field.field());
            if(mode!=null&&!field.modes().contains(mode))throw new SecurityException("DATA_FIELD_MODE_UNSUPPORTED");
            if(mode==FieldSecurity.Mode.HIDDEN)continue;
            if(mode==FieldSecurity.Mode.MASKED){
                if(value!=null&&!(value instanceof String))throw new SecurityException("DATA_FIELD_OUTPUT_DENIED");
                value=FieldSecurity.display(field.kind(),(String)value,mode);
            }
            result.put(field.field(),value);
        }
        return Collections.unmodifiableMap(result);
    }

    @Override public ProjectedRecord projectWithMetadata(AccessAuthorization.Subject subject, String resource, Map<String, ?> values) {
        var modes = restrictions(subject, resource);
        var scope = subject.tenantId() == null ? PermissionCatalog.ScopeType.PLATFORM : PermissionCatalog.ScopeType.TENANT;
        var result = new LinkedHashMap<String, Object>();
        var masked = new LinkedHashSet<String>();
        var declared = catalog.fields(scope).stream().filter(field -> field.resource().equals(resource)).toList();
        for (var field : declared) {
            if (values == null || !values.containsKey(field.field())) continue;
            var mode = modes.get(field.field());
            Object value = values.get(field.field());
            if (mode != null && !field.modes().contains(mode)) throw new SecurityException("DATA_FIELD_MODE_UNSUPPORTED");
            if (mode == FieldSecurity.Mode.HIDDEN) continue;
            if (mode == FieldSecurity.Mode.MASKED) {
                masked.add(field.field());
                if (value instanceof Number) {
                    // 数值/金额敏感列置空并通过 maskedFields 标记，禁止把数值隐式转为字符串破坏契约。
                    value = null;
                } else if (value == null || value instanceof String) {
                    value = FieldSecurity.display(field.kind(), (String) value, mode);
                } else {
                    throw new SecurityException("DATA_FIELD_OUTPUT_DENIED");
                }
            }
            result.put(field.field(), value);
        }
        return new ProjectedRecord(Collections.unmodifiableMap(result), modes, Set.copyOf(masked));
    }

    @Override public void assertWritable(AccessAuthorization.Subject subject, String resource,
                                         Map<String, ?> submittedFields, Map<String, ?> currentValues) {
        if (submittedFields == null || submittedFields.isEmpty()) return;
        var modes = restrictions(subject, resource);
        if (modes.isEmpty()) return;
        var scope = subject.tenantId() == null ? PermissionCatalog.ScopeType.PLATFORM : PermissionCatalog.ScopeType.TENANT;
        var kinds = new HashMap<String, FieldSecurity.Kind>();
        for (var descriptor : catalog.fields(scope)) {
            if (descriptor.resource().equals(resource)) {
                kinds.put(descriptor.field(), descriptor.kind());
            }
        }
        var existing = currentValues == null ? Map.<String, Object>of() : currentValues;
        for (var entry : submittedFields.entrySet()) {
            String field = entry.getKey();
            FieldSecurity.Mode mode = modes.get(field);
            if (mode == null) continue;
            Object submitted = entry.getValue();
            Object current = existing.get(field);
            if (mode == FieldSecurity.Mode.HIDDEN) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
            if (FieldSecurity.looksMaskedPlaceholder(kinds.get(field), submitted, current)) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
            if (!Objects.equals(submitted, current)) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
        }
    }

    /** 最大嵌套深度为 64 层；超限直接拒绝响应，不能在异常时返回未处理原文。 */
    private Object project(AccessAuthorization.Subject subject,Object value,Map<String,Map<String,FieldSecurity.Mode>> cache,int depth) {
        if(value==null)return null;
        if(depth>64)throw new SecurityException("Protected response nesting limit exceeded");
        if(value instanceof List<?> list)return list.stream().map(item->project(subject,item,cache,depth+1)).toList();
        if(value instanceof Set<?> set){var result=new LinkedHashSet<>();set.forEach(item->result.add(project(subject,item,cache,depth+1)));return result;}
        if(value instanceof Map<?,?> map){var result=new LinkedHashMap<>();map.forEach((key,item)->result.put(key,project(subject,item,cache,depth+1)));return result;}
        Class<?> type=value.getClass();
        if(type.isArray()&&!type.componentType().isPrimitive()){Object result=Array.newInstance(type.componentType(),Array.getLength(value));for(int i=0;i<Array.getLength(value);i++)Array.set(result,i,project(subject,Array.get(value,i),cache,depth+1));return result;}
        // 业务模块已绑定的响应也须使用同一投影；对未登记的外部类型不做反射遍历。
        if(!type.isRecord()||(!bindings.containsKey(type)&&!type.getName().startsWith("com.appnexus.platform.")))return value;
        var binding=bindings.get(type);
        var resource=binding==null?null:binding.resource();
        Map<String,FieldSecurity.Mode> modes=Map.of();
        if(resource!=null) {
            var scope=subject!=null&&subject.tenantId()!=null?PermissionCatalog.ScopeType.TENANT:PermissionCatalog.ScopeType.PLATFORM;
            if(binding.scope()!=scope)throw new SecurityException("Protected response management scope mismatch");
            modes=cache.computeIfAbsent(resource.resource(),ignored->restrictions(subject,resource.resource()));
        }
        var components=type.getRecordComponents();var arguments=new Object[components.length];var types=new Class<?>[components.length];
        try {
            for(int i=0;i<components.length;i++) {
                var component=components[i];types[i]=component.getType();Object original=component.getAccessor().invoke(value);
                var field=resource==null?null:resource.fields().stream().filter(f->f.field().equals(component.getName())).findFirst().orElse(null);
                if (field != null && resource != null) {
                    var mode = modes.get(component.getName());
                    if (Number.class.isAssignableFrom(component.getType())) {
                        arguments[i] = (mode == FieldSecurity.Mode.HIDDEN || mode == FieldSecurity.Mode.MASKED) ? null : original;
                    } else {
                        arguments[i] = FieldSecurity.display(field.kind(), (String) original, mode);
                    }
                } else {
                    arguments[i] = project(subject, original, cache, depth + 1);
                }
                if(resource!=null&&component.getName().equals("restrictedFields")&&component.getType()==Set.class)arguments[i]=Set.copyOf(modes.keySet());
            }
            return type.getDeclaredConstructor(types).newInstance(arguments);
        }catch(ReflectiveOperationException error){throw new SecurityException("Cannot enforce protected response projection",error);}
    }
}
