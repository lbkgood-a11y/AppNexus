package com.appnexus.masterdata.adapter.web.organization;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** 组织类型、关系、岗位及任职的 Provider 和专用 HTTP 映射共用字段契约。 */
enum OrganizationFieldModels {
    TYPE("tenant_organization_type",Set.of("code","name"),Set.of("name","enabled","version"),Map.of()),
    RELATION("tenant_organization_relation",Set.of("relationType","sourceId","targetId"),Set.of("version"),
            Map.of("sourceName","组织名称，依据 sourceId","targetName","组织名称，依据 targetId","relationTypeName","关系类型字典，依据 relationType")),
    POSITION("tenant_organization_position",Set.of("organizationId","code","name"),Set.of("name","enabled","version"),
            Map.of("organizationName","组织名称，依据 organizationId")),
    ASSIGNMENT("tenant_person_position",Set.of("personId","positionId","startsAt","endsAt"),Set.of("endsAt","enabled","version"),
            Map.of("personName","人员名称，依据 personId","positionName","岗位名称，依据 positionId"));

    final ObjectFieldModel model;

    OrganizationFieldModels(String table,Set<String> create,Set<String> change,Map<String,String> names) {
        String source=table+".";
        Map<String,Field> fields=new LinkedHashMap<>();
        fields.put("id",new Field("UUID",source+"id，服务端生成"));
        fields.put("tenantId",new Field("UUID",source+"tenant_id，来自已验证租户"));
        fields.put("enabled",new Field("BOOLEAN",source+"enabled，创建时默认启用"));
        fields.put("version",new Field("LONG",source+"version，服务端并发版本"));
        for(String key:create) {
            String column=key.replaceAll("([a-z])([A-Z])","$1_$2").toLowerCase(Locale.ROOT);
            String type=key.endsWith("Id")?"UUID":key.endsWith("At")?"TIMESTAMP":"TEXT";
            fields.put(key,new Field(type,source+column+"，由组织用例校验请求后维护"));
        }
        if(table.equals("tenant_person_position")) {
            fields.put("remarks",new Field("TEXT",source+"remarks，任职备注，组织端点不维护"));
            fields.put("startUnspecified",new Field("BOOLEAN",source+"start_unspecified，记录原任职开始日期是否缺省"));
        }
        for (String actor:List.of("created","updated")) {
            fields.put("audit."+actor+"By",new Field("UUID",source+actor+"_by，可信审计账号"));
            fields.put("audit."+actor+"At",new Field("TIMESTAMP",source+actor+"_at，数据库 UTC 时间"));
            fields.put("audit."+actor+"ByName",new Field("TEXT",source+actor+"_by，经统一审计名称解析"));
        }
        names.forEach((key,value)->fields.put(key,new Field("TEXT","ResponseReferenceNames 授权回填"+value)));
        var returned=new HashSet<>(create);
        returned.addAll(Set.of("id","version"));
        boolean relation=table.equals("tenant_organization_relation");
        if (!relation) returned.add("enabled");
        var list=new HashSet<>(returned);
        list.addAll(names.keySet());
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        model=new ObjectFieldModel(fields,Map.of("list",new Access(list,Set.of()),
                "create",new Access(returned,create),relation?"delete":"update",new Access(relation?Set.of():returned,change)));
    }

    /** 在绑定业务 DTO 之前拒绝未声明字段，并复用应用已有 JSON 类型转换。 */
    <T> T input(String operation,Map<String,Object> body,JsonMapper json,Class<T> type) {
        if(!model.operations().get(operation).accepts(body,""))throw new IllegalArgumentException("未声明的组织字段");
        try{return json.convertValue(body,type);}
        catch(tools.jackson.core.JacksonException failure){throw new IllegalArgumentException("组织字段类型不正确",failure);}
    }

    /** 原用例完成范围检查后选择本操作字段，列表名称和审计由响应增强器补充。 */
    Map<String,Object> result(String operation,Object row,JsonMapper json) {
        return model.operations().get(operation).project(json.convertValue(row,Map.class),"");
    }
}
