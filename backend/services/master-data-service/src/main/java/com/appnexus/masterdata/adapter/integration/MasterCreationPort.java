package com.appnexus.masterdata.adapter.integration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.masterdata.api.masterdata.MasterData;
import com.appnexus.masterdata.api.masterdata.MasterData.Kind;
import com.appnexus.masterdata.api.masterdata.MasterDataManagement;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.*;
import java.util.function.Supplier;

/** 主档唯一声明共用的契约投影与类型化目标适配。只接收平台复核的映射，不传审计、组织或启停参数。 */
public final class MasterCreationPort implements CreationPort {
    private final Kind kind;
    private final Supplier<MasterDataManagement> records;
    private final Supplier<TenantAccess> tenants;
    /** @param kind 由原 Provider 固定的业务类型
     * @param records 延迟取得实际主档用例，避免对象声明装配循环
     * @param tenants 可信成员查询端口
     */
    public MasterCreationPort(Kind kind,Supplier<MasterDataManagement> records,Supplier<TenantAccess> tenants){
        this.kind=kind;this.records=records;this.tenants=tenants;
    }
    /** {@inheritDoc} */
    @Override public CreationSchema schema(){
        var basic=Map.of("code","CODE","name","TEXT");
        var storage=Map.of("code","CODE","name","TEXT","capacity","TONNES");
        var child=Map.of("code","CODE","name","TEXT","parentCode","PARENT","capacity","TONNES","remarks","TEXT");
        var required=Set.of("code","name","parentCode");
        return switch(kind){
            case PARTNER -> new CreationSchema(1,basic,Map.of(),Set.of(),"",false);
            case COUNTRY_REGION -> new CreationSchema(1,basic,Map.of(),Set.of(),"",false);
            case WAREHOUSE -> new CreationSchema(2,storage,Map.of("code","CODE","name","TEXT","shortName","TEXT","remarks","TEXT"),Set.of("code","name"),"",false);
            case STORAGE_AREA -> new CreationSchema(3,storage,child,required,"Warehouse",false);
            case STORAGE_LOCATION -> new CreationSchema(4,Map.of(),child,required,"StorageArea",false);
            case SUBDIVISION -> new CreationSchema(2,Map.of(),Map.of("code","CODE","name","TEXT","parentCode","PARENT"),required,"CountryRegion",true);
        };
    }
    /** {@inheritDoc} */
    @Override public String create(Context c,Map<String,String> values){
        var schema=schema();
        if(schema.inputs().isEmpty()||!schema.inputs().keySet().containsAll(values.keySet())||
                !values.keySet().containsAll(schema.required()))throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
        var trusted=subject(c);
        var attributes=new HashMap<>(values);
        String code=attributes.remove("code"),name=attributes.remove("name");
        return records.get().create(trusted,kind,new MasterData.Input(code,name,attributes,0)).get("id");
    }

    /** 只使用重新核验的有效成员；异步执行不复制原浏览器人员会话。 */
    private VerifiedTenantContext subject(Context c){
        var actor=UUID.fromString(c.actorId());
        var tenant=UUID.fromString(c.tenantId());
        var member=tenants.get().available(actor).stream().filter(m->m.tenantId().equals(tenant)).findFirst()
            .orElseThrow(()->new Rejection(403,"BUSINESS_OBJECT_ACCESS_DENIED"));
        return new VerifiedTenantContext(actor,tenant,member.memberId(),1,
            c.personId()==null?null:UUID.fromString(c.personId()),c.organizationId()==null?null:UUID.fromString(c.organizationId()));
    }

    /** {@inheritDoc} */
    @Override public java.util.List<String> sourceOperations(){
        return schema().outputs().isEmpty()?java.util.List.of():java.util.List.of("create","update","setStatus");
    }

    /** {@inheritDoc} */
    @Override public Set<String> targetOperations(){
        return switch(kind){
            case STORAGE_AREA,STORAGE_LOCATION -> Set.of("create","update","setStatus");
            case SUBDIVISION,WAREHOUSE -> Set.of("create","setStatus");
            default -> Set.of();
        };
    }

    /** {@inheritDoc} */
    @Override public Map<String,String> updateInputs(){
        return targetOperations().contains("update")?Map.of("name","TEXT","remarks","TEXT","capacity","TONNES"):Map.of();
    }

    private MasterData.Row read(Context context,String id){
        var rows=records.get().list(subject(context),kind,"",null,1,1,id).rows();
        if(rows.size()!=1||!id.equalsIgnoreCase(rows.getFirst().id()))throw new SecurityException();
        return rows.getFirst();
    }
    /** {@inheritDoc} */
    @Override public OperationFacts inspect(Context context,String id){
        var row=read(context,id);
        var values=new LinkedHashMap<String,String>();
        values.put("code",row.code());
        values.put("name",row.name());
        values.put("enabled",Boolean.toString(row.enabled()));
        if(schema().outputs().containsKey("capacity"))values.put("capacity",Objects.toString(row.attributes().get("capacity"),""));
        return new OperationFacts(row.version(),Map.copyOf(values));
    }
    /** {@inheritDoc} */
    @Override public long apply(Context context,String operation,String id,long version,Map<String,String> values){
        if(!targetOperations().contains(operation))throw new SecurityException();
        var row=read(context,id);
        if(row.version()!=version)throw new Rejection(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
        if("setStatus".equals(operation)&&values.keySet().equals(Set.of("enabled"))&&
                Set.of("true","false").contains(values.get("enabled"))){
            // 状态同步已经满足时不重复写入，不伪造版本推进，也不生成新的启停事件。
            if(row.enabled()==Boolean.parseBoolean(values.get("enabled")))return version;
            records.get().setStatus(subject(context),kind,id,new MasterData.Status(Boolean.valueOf(values.get("enabled")),version));
        }else if("update".equals(operation)&&!values.isEmpty()&&updateInputs().keySet().containsAll(values.keySet())){
            // 只允许修改历史创建的库区或库位，编码和父级以及未映射的属性沿用授权重读值。
            var attributes=new HashMap<>(row.attributes());
            for(String key:List.of("capacity","remarks"))if(values.containsKey(key))attributes.put(key,values.get(key));
            records.get().update(subject(context),kind,id,new MasterData.Input(row.code(),
                values.getOrDefault("name",row.name()),attributes,version));
        }else throw new SecurityException();
        return version+1;
    }
}
