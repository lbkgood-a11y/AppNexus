package com.appnexus.bulkwarehousing.adapter.integration.inboundexecution;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import static com.appnexus.bulkwarehousing.api.inboundexecution.CommodityTemplates.*;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 品类模板业务配置的唯一声明。 */
public final class CommodityTemplateDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        Map<String,ObjectFieldModel.Field> fields=new java.util.LinkedHashMap<>();
        String table="bw_commodity_template.";
        fields.put("id",new ObjectFieldModel.Field("UUID",table+"id，服务端生成模板版本标识"));
        fields.put("tenantId",new ObjectFieldModel.Field("UUID",table+"tenant_id，可信当前租户"));
        fields.put("draft.code",new ObjectFieldModel.Field("TEXT",table+"template_code，模板逻辑编码"));
        fields.put("draft.version",new ObjectFieldModel.Field("INTEGER",table+"version，业务模板版本"));
        fields.put("status",new ObjectFieldModel.Field("TEXT",table+"status，草稿、发布及退役状态"));
        fields.put("rowVersion",new ObjectFieldModel.Field("LONG",table+"row_version，服务端并发版本"));
        fields.put("rawDefinition",new ObjectFieldModel.Field("JSON",table+"definition，受控的策略定义 JSON"));
        for(String column:List.of("metering_strategy","quality_gate_strategy","deduction_strategy","stock_granularity"))
            fields.put(column,new ObjectFieldModel.Field("TEXT",table+column+"，用例根据类型化策略生成"));
        fields.put("draft.profile",new ObjectFieldModel.Field("ENUM","CommodityTemplateMapper.SELECT 依据 stock_granularity 和 deduction_strategy 计算策略类型"));
        for(String prefix:List.of("created","updated")){
            fields.put("audit."+prefix+"By",new ObjectFieldModel.Field("UUID",table+prefix+"_by，可信操作账号"));
            fields.put("audit."+prefix+"At",new ObjectFieldModel.Field("TIMESTAMP",table+prefix+"_at，数据库 UTC 时间"));
            fields.put("audit."+prefix+"ByName",new ObjectFieldModel.Field("TEXT",table+prefix+"_by，经统一审计名称解析"));
        }
        var definition=new java.util.LinkedHashMap<String,String>();
        definition.put("noticeProductIds","UUID_LIST");
        definition.put("maxVarianceRatio","DECIMAL");definition.put("requireBothWeights","BOOLEAN");
        for(String key:List.of("unit","minimum","maximum","acceptMinimum","acceptMaximum"))
            definition.put("qualityMetrics.*."+key,key.equals("unit")?"TEXT":"DECIMAL");
        definition.put("deductionFormula.version","TEXT");
        for(String part:List.of("moisture","impurity"))for(String key:List.of("metric","baseline","multiplier"))
            definition.put("deductionFormula."+part+"."+key,key.equals("metric")?"TEXT":"DECIMAL");
        var draft=new java.util.HashSet<>(Set.of("draft.code","draft.version","draft.profile"));
        definition.forEach((key,type)->{
            fields.put("draft.definition."+key,new ObjectFieldModel.Field(type,table+"definition，JSON 子字段 "+key+"，动态指标键由 LabQualityRules 校验"));
            draft.add("draft.definition."+key);
        });
        var output=new java.util.HashSet<>(draft);output.addAll(Set.of("id","status","rowVersion"));
        var list=new java.util.HashSet<>(output);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var save=new java.util.HashSet<>(draft);save.add("rowVersion");
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(list,Set.of()),
                "save",new ObjectFieldModel.Access(output,save),"publish",new ObjectFieldModel.Access(output,Set.of("rowVersion"))));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** {@inheritDoc} */
    @Override public Descriptor descriptor(){
        var list=DedicatedOperations.operation("BulkCommodityTemplate","list","查询品类模板","List commodity templates",READ,page("GET",PATH));
        var save=DedicatedOperations.operation("BulkCommodityTemplate","save","保存品类模板草稿","Save commodity template draft",WRITE,
                page("POST",PATH),page("PUT",PATH+"/{id}"));
        var publish=DedicatedOperations.operation("BulkCommodityTemplate","publish","发布品类模板","Publish commodity template",PUBLISH,
                page("POST",PATH+"/{id}:publish"));
        return new Descriptor(OBJECT,"入库品类模板","Inbound commodity template","bulk-warehousing",1,Category.CONFIGURATION,
                List.of(),List.of(list,save,publish),new DataAccess("TENANT",
                List.of(new DataResource(RESOURCE,"","入库品类模板","Inbound commodity template",List.of())),
                Map.of("list",Set.of("ALL"),"save",Set.of("ALL"),"publish",Set.of("ALL"))));
    }
    private static PageOperation page(String method,String path){
        return new PageOperation("warehousing/inbound-templates","/warehousing/inbound-templates","入库品类模板",
                "Inbound commodity templates",method,path);
    }
}
