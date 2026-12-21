package com.appnexus.masterdata.adapter.persistence.masterdata;

import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.adapter.persistence.MasterDataReferenceNameMapper;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;
import com.appnexus.masterdata.domain.partner.PartnerRules;
import com.appnexus.masterdata.adapter.persistence.ProductAccess;
import com.appnexus.platform.authorization.*;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 主数据模块批量定位名称，沿用原租户、对象范围和目录权限。 */
@Service
public final class MyBatisMasterDataReferenceNames implements MasterDataReferenceNames {
    private static final String UNIT_READ="masterdata.productunit:read";
    private final MasterDataReferenceNameMapper mapper;
    private final PartnerDataAccess partner;
    private final ProductAccess product;
    private final StandardCrudScope warehouse;
    private final AccessPlanning planning;
    private final RowAccessControl rows;
    private final AccessAuthorization authorization;
    private final ScopedWriteGate gate;
    private final TransactionTemplate transaction;

    /** @param mapper 自有表名称投影 @param partner 客商读取范围 @param product 商品读取范围
     * @param planning 公共权限计划 @param rows 公共行范围 @param references 权限引用目录
     * @param authorization 权威功能准入 @param gate 单位目录许可 @param manager 宿主数据库事务管理器 */
    public MyBatisMasterDataReferenceNames(MasterDataReferenceNameMapper mapper,PartnerDataAccess partner,
            ProductAccess product,AccessPlanning planning,RowAccessControl rows,DataAccessReferences references,
            AccessAuthorization authorization,ScopedWriteGate gate,PlatformTransactionManager manager){
        this.mapper=mapper;
        this.partner=partner;
        this.product=product;
        this.planning=planning;
        this.rows=rows;
        this.warehouse=new StandardCrudScope(planning,rows,references,MyBatisMasterDataRelations.warehouseMapping(""));
        this.authorization=authorization;
        this.gate=gate;
        this.transaction=new TransactionTemplate(manager);
    }

    /** {@inheritDoc} */
    @Override public Map<Key,String> load(VerifiedTenantContext context,List<Key> keys){
        if(keys.size()>ReferenceNames.MAX_BATCH)throw new IllegalArgumentException("REFERENCE_BATCH_TOO_LARGE");
        var ids=new HashMap<String,Set<String>>();
        for(Key key:keys){
            String id=UUID.fromString(key.value()).toString();
            ids.computeIfAbsent(key.type(),ignored->new LinkedHashSet<>()).add(id);
        }
        return read(context,ids);
    }

    /** {@inheritDoc} */
    @Override public List<ProductUnitCheck> incompatibleProductUnits(
            VerifiedTenantContext context, Collection<ProductUnitCheck> productUnits){
        if(productUnits==null||productUnits.isEmpty())return List.of();
        var pairs=List.copyOf(productUnits);
        var subject=new AccessAuthorization.Subject(context.accountId(),context.tenantId(),context.memberId(),
            context.personId(),context.organizationId());
        var productScope=visible(()->product.predicate(context,"read"));
        if(productScope==null||!authorization.hasPermission(subject,UNIT_READ))return pairs;
        String tenant=context.tenantId().toString();
        var productIds=pairs.stream().map(p->p.productId().toString()).distinct().toList();
        var productsById=new HashMap<String,Map<String,Object>>();
        for(int i=0;i<productIds.size();i+=ReferenceNames.MAX_BATCH){
            var batch=productIds.subList(i,Math.min(productIds.size(),i+ReferenceNames.MAX_BATCH));
            for(var row:mapper.productUnits(tenant,batch,productScope)){
                productsById.put(normalizedId(row.get("id")),row);
            }
        }
        var unitIds=new LinkedHashSet<String>();
        for(var pair:pairs)unitIds.add(pair.unitId().toString());
        for(var row:productsById.values()){
            String base=normalizedId(row.get("baseUnitId"));
            if(base!=null)unitIds.add(base);
        }
        var unitMeta=new HashMap<String,Map<String,Object>>();
        var conversionEdges=new HashSet<String>();
        if(!unitIds.isEmpty()){
            var unitList=List.copyOf(unitIds);
            transaction.execute(status->{
                gate.authorizeCatalogPublication(authorization,subject,UNIT_READ);
                for(int i=0;i<unitList.size();i+=ReferenceNames.MAX_BATCH){
                    var batch=unitList.subList(i,Math.min(unitList.size(),i+ReferenceNames.MAX_BATCH));
                    for(var row:mapper.unitMetadata(tenant,batch))unitMeta.put(normalizedId(row.get("id")),row);
                    for(var conv:mapper.unitConversions(tenant,batch)){
                        String s=normalizedId(conv.get("sourceId")),t=normalizedId(conv.get("targetId"));
                        if(s!=null&&t!=null){conversionEdges.add(s+"|"+t);conversionEdges.add(t+"|"+s);}
                    }
                }
                return null;
            });
        }
        var incompatible=new ArrayList<ProductUnitCheck>();
        for(var pair:pairs){
            String pid=pair.productId().toString().toLowerCase(Locale.ROOT);
            String uid=pair.unitId().toString().toLowerCase(Locale.ROOT);
            var productRow=productsById.get(pid);
            var unitRow=unitMeta.get(uid);
            if(productRow==null||unitRow==null||!enabled(unitRow)){
                incompatible.add(pair);continue;
            }
            String baseId=normalizedId(productRow.get("baseUnitId"));
            if(baseId==null||baseId.equals(uid))continue;
            if(measurementConfiguredUnits(productRow.get("measurementConfig")).contains(uid))continue;
            if(conversionEdges.contains(baseId+"|"+uid))continue;
            var baseRow=unitMeta.get(baseId);
            String baseDim=baseRow!=null&&baseRow.get("dimensionCode") instanceof String s&&!s.isBlank()?s:null;
            String unitDim=unitRow.get("dimensionCode") instanceof String s&&!s.isBlank()?s:null;
            if(baseDim!=null&&baseDim.equals(unitDim))continue;
            incompatible.add(pair);
        }
        return List.copyOf(incompatible);
    }

    private static String normalizedId(Object value){
        return value instanceof String s&&!s.isBlank()?s.toLowerCase(Locale.ROOT):null;
    }

    private static Set<String> measurementConfiguredUnits(Object raw){
        if(!(raw instanceof String json)||json.isBlank())return Set.of();
        try{
            var tree=new tools.jackson.databind.json.JsonMapper().readTree(json);
            var ids=new HashSet<String>();
            for(String section:List.of("units","packaging")){
                var array=tree.get(section);
                if(array!=null&&array.isArray()){
                    for(var item:array){
                        var idNode=item.get("unitId");
                        if(idNode!=null&&!idNode.isNull()&&!idNode.asString("").isBlank()){
                            ids.add(idNode.asString("").toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            return ids;
        }catch(Exception ignored){
            return Set.of();
        }
    }

    /** 按对象类型执行固定批量查询，原对象拒绝时整个类型不可见。 */
    private Map<Key,String> read(VerifiedTenantContext context,Map<String,Set<String>> ids){
        var result=new HashMap<Key,String>();
        var subject=new AccessAuthorization.Subject(context.accountId(),context.tenantId(),context.memberId(),
            context.personId(),context.organizationId());
        String tenant=context.tenantId().toString();
        if(ids.containsKey(WAREHOUSE)||ids.containsKey(ACTIVE_WAREHOUSE)||ids.containsKey(AREA)||ids.containsKey(LOCATION)){
            RowAccessControl.Predicate scope;
            try{scope=warehouse.predicate(warehouse.plan(subject,"read"));}
            catch(SecurityException denied){scope=null;}
            if(scope!=null){
                var requested=union(ids,WAREHOUSE,ACTIVE_WAREHOUSE);
                if(!requested.isEmpty())putActive(result,WAREHOUSE,ACTIVE_WAREHOUSE,mapper.warehouses(tenant,requested,scope));
                if(ids.containsKey(AREA))put(result,AREA,"name",mapper.areas(tenant,batch(ids,AREA),scope));
                if(ids.containsKey(LOCATION))put(result,LOCATION,"name",mapper.locations(tenant,batch(ids,LOCATION),scope));
            }
        }
        var partnerIds = new LinkedHashSet<>(union(ids, PARTNER, ACTIVE_PARTNER));
        partnerIds.addAll(batch(ids, ACTIVE_CUSTOMER));
        partnerIds.addAll(batch(ids, ACTIVE_SUPPLIER));
        if (!partnerIds.isEmpty()) {
            var scope = visible(() -> partner.compiled(partner.plan(context, "read")));
            if (scope != null) {
                var partners = mapper.partners(tenant, List.copyOf(partnerIds), scope);
                putActive(result, PARTNER, ACTIVE_PARTNER, partners);
                putActivePartnerRole(result, ACTIVE_CUSTOMER, "CUSTOMER", partners);
                putActivePartnerRole(result, ACTIVE_SUPPLIER, "SUPPLIER", partners);
            }
        }
        if(ids.containsKey(PRODUCT)||ids.containsKey(SPECIFICATION)||ids.containsKey(SKU)||ids.containsKey(SKU_SPECIFICATION)){
            var scope=visible(()->product.predicate(context,"read"));
            if(scope!=null){
                if(ids.containsKey(PRODUCT))put(result,PRODUCT,"name",mapper.products(tenant,batch(ids,PRODUCT),scope));
                if(ids.containsKey(SPECIFICATION))put(result,SPECIFICATION,"name",mapper.specifications(tenant,batch(ids,SPECIFICATION),scope));
                var skus=new LinkedHashSet<>(batch(ids,SKU));
                skus.addAll(batch(ids,SKU_SPECIFICATION));
                if(!skus.isEmpty()){
                    var loaded=mapper.skus(tenant,List.copyOf(skus),scope);
                    put(result,SKU,"sku_code",loaded);
                    put(result,SKU_SPECIFICATION,"name",loaded);
                }
            }
        }
        if(ids.containsKey(PRODUCT_UNIT)&&authorization.hasPermission(subject,UNIT_READ)){
            var units=transaction.execute(status->{
                gate.authorizeCatalogPublication(authorization,subject,UNIT_READ);
                return mapper.units(tenant,batch(ids,PRODUCT_UNIT));
            });
            put(result,PRODUCT_UNIT,"name",units);
        }
        var groupIds=union(ids,ACCOUNTING_GROUP,ACTIVE_ACCOUNTING_GROUP);
        if(!groupIds.isEmpty()){
            RowAccessControl.Predicate scope=null;
            try{
                var plan=planning.plan(subject,"masterdata.accountinggroup:read","masterdata.accountinggroup");
                var compiled=rows.predicate(plan,new RowAccessControl.Mapping(
                    "masterdata.accountinggroup",
                    new RowAccessControl.Column("g.id",DataGrantRules.ValueType.UUID),
                    new RowAccessControl.Column("g.organization_id",DataGrantRules.ValueType.UUID),
                    Map.of("organizationId",new RowAccessControl.Column("g.organization_id",DataGrantRules.ValueType.UUID),
                        "code",new RowAccessControl.Column("g.code",DataGrantRules.ValueType.TEXT),
                        "name",new RowAccessControl.Column("g.name",DataGrantRules.ValueType.TEXT),
                        "createdBy",new RowAccessControl.Column("g.created_by",DataGrantRules.ValueType.UUID))));
                scope=new RowAccessControl.Predicate(compiled.sql(),compiled.parameters(),plan);
            }catch(SecurityException|Rejection denied){scope=null;}
            if(scope!=null){
                putActive(result,ACCOUNTING_GROUP,ACTIVE_ACCOUNTING_GROUP,
                    mapper.accountingGroups(tenant,groupIds,scope));
            }
        }
        result.keySet().removeIf(key->!ids.getOrDefault(key.type(),Set.of()).contains(key.value()));
        return Map.copyOf(result);
    }

    /** 权限拒绝返回空；持久化或服务故障应向调用方传播。 */
    private static <T> T visible(Supplier<T> read){
        try{return read.get();}
        catch(Rejection denied){if(denied.status==403)return null;throw denied;}
    }

    /** 将固定 SQL 投影转成公开引用键，空名称不进入展示结果。 */
    private static void put(Map<Key,String> target,String type,String field,List<Map<String,Object>> rows){
        for(var row:rows)if(row.get(field) instanceof String name&&!name.isBlank()){
            target.put(new Key(type,(String)row.get("id")),name);
        }
    }

    /** 历史读取和有效引用检查共享查询，但以不同键表达启用条件。 */
    private static void putActive(Map<Key,String> target,String type,String active,List<Map<String,Object>> rows){
        put(target,type,"name",rows);
        put(target,active,"name",rows.stream().filter(MyBatisMasterDataReferenceNames::enabled).toList());
    }

    /** 分类按完整业务值匹配。仅返回满足启用和角色条件的名称，不在响应中暴露分类原值。 */
    private static void putActivePartnerRole(Map<Key, String> target, String type, String role,
                                             List<Map<String, Object>> rows) {
        put(target, type, "name", rows.stream().filter(row -> enabled(row)
                && row.get("partner_type") instanceof String roles
                && PartnerRules.roleCodes(roles).contains(role)).toList());
    }

    private static boolean enabled(Map<String, Object> row) {
        return Boolean.TRUE.equals(row.get("enabled"))
                || row.get("enabled") instanceof Number value && value.intValue() != 0;
    }

    private static List<String> union(Map<String,Set<String>> ids,String first,String second){
        var result=new LinkedHashSet<>(batch(ids,first));
        result.addAll(batch(ids,second));
        return List.copyOf(result);
    }

    private static List<String> batch(Map<String,Set<String>> ids,String type){
        return List.copyOf(ids.getOrDefault(type,Set.of()));
    }
}
