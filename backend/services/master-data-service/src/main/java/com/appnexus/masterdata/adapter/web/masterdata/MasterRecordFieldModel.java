package com.appnexus.masterdata.adapter.web.masterdata;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import com.appnexus.masterdata.api.masterdata.MasterData.Kind;
import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;
import java.util.*;
import tools.jackson.databind.json.JsonMapper;

/** 地理及仓储主档共用的主档及状态历史字段声明；表和属性映射只来自固定 Kind。 */
final class MasterRecordFieldModel {
    private MasterRecordFieldModel() {}

    private static final Map<Kind,ObjectFieldModel> MODELS = Map.of(
            Kind.STORAGE_AREA, build(Kind.STORAGE_AREA), Kind.STORAGE_LOCATION, build(Kind.STORAGE_LOCATION),
            Kind.COUNTRY_REGION, build(Kind.COUNTRY_REGION), Kind.SUBDIVISION, build(Kind.SUBDIVISION));

    static ObjectFieldModel of(Kind kind) { return Objects.requireNonNull(MODELS.get(kind)); }

    private static ObjectFieldModel build(Kind kind) {
        Map<String,Field> fields = new LinkedHashMap<>();
        String table = kind.table() + ".";
        fields.put("id", new Field("UUID", table + "id，服务端生成"));
        fields.put("tenantId", new Field("UUID", table + "tenant_id，可信租户"));
        fields.put("code", new Field("TEXT", table + "code，创建输入；修改时用于一致性检查"));
        fields.put("name", new Field("TEXT", table + "name，维护输入"));
        fields.put("enabled", new Field("BOOLEAN", table + "enabled，默认启用，由启停操作修改"));
        fields.put("version", new Field("LONG", table + "version，服务端递增，请求版本用于并发检查"));
        Set<String> writable = new HashSet<>(Set.of("code","name","version"));
        Set<String> readable = new HashSet<>(Set.of("id","code","name","enabled","version"));
        for (String attribute : kind.fields()) {
            String key = "attributes." + attribute;
            fields.put(key, new Field("TEXT", table + kind.column(attribute) + "，经主数据规则校验的属性"));
            writable.add(key);
            readable.add(key);
        }
        if (kind == Kind.COUNTRY_REGION || kind == Kind.SUBDIVISION) {
            for (String key : List.of("code","name","originalName","hierarchyCode","parentCode","parentHierarchyCode","leaf")) {
                fields.put("tree."+key, new Field(key.equals("leaf")?"BOOLEAN":"TEXT",
                        "TenantGeography.children 由标准地理快照与可信租户地理主档计算 GeographyHierarchy.Node."+key));
                readable.add("tree."+key);
            }
            for (String key : List.of("code","name")) {
                fields.put("standard."+key,new Field("TEXT","GeographyStandards.page 的标准快照 Entry."+key));
                readable.add("standard."+key);
            }
            List<String> standardKeys = kind == Kind.COUNTRY_REGION ? List.of("alpha3Code","numericCode")
                    : List.of("countryCode","subdivisionType","parentCode");
            for (String key : standardKeys) {
                fields.put("standard.attributes."+key,new Field("TEXT","GeographyStandards 的标准快照属性 "+key));
                readable.add("standard.attributes."+key);
            }
            fields.put("parentCodeName",new Field("TEXT","授权地理名称解析读取 attributes.parentCode"));
            readable.add("parentCodeName");
            if (kind == Kind.SUBDIVISION) {
                fields.put("countryCodeName",new Field("TEXT","授权地理名称解析读取 attributes.countryCode"));
                readable.add("countryCodeName");
            }
        }
        audit(fields, "audit.", table);
        for (String key : fields.keySet()) if (key.startsWith("audit.")) readable.add(key);
        String history = "md_master_status_change.";
        fields.put("history.id", new Field("LONG", history + "id，数据库生成"));
        fields.put("history.tenantId", new Field("UUID", history + "tenant_id，可信租户"));
        fields.put("history.objectType", new Field("TEXT", history + "object_type，服务端固定对象类型"));
        fields.put("history.objectId", new Field("UUID", history + "object_id，授权后的目标档案"));
        fields.put("history.version", new Field("LONG", history + "to_version，成功变更后的版本"));
        fields.put("history.beforeEnabled", new Field("BOOLEAN", history + "before_enabled，更新前快照"));
        fields.put("history.afterEnabled", new Field("BOOLEAN", history + "after_enabled，更新后快照"));
        audit(fields, "history.", history);
        return new ObjectFieldModel(fields, Map.of(
                "list", new Access(readable, Set.of()),
                "create", new Access(Set.of("id"), writable),
                "update", new Access(Set.of(), writable),
                "setStatus", new Access(Set.of(), Set.of("enabled","version")),
                "readStatusHistory", new Access(Set.of("history.version","history.beforeEnabled",
                        "history.afterEnabled","history.createdAt","history.createdBy","history.createdByName"), Set.of())));
    }

    private static void audit(Map<String,Field> fields, String prefix, String table) {
        fields.put(prefix+"createdBy", new Field("UUID", table+"created_by，可信创建账号"));
        fields.put(prefix+"updatedBy", new Field("UUID", table+"updated_by，可信修改账号"));
        fields.put(prefix+"createdAt", new Field("TIMESTAMP", table+"created_at，数据库 UTC 时间"));
        fields.put(prefix+"updatedAt", new Field("TIMESTAMP", table+"updated_at，数据库 UTC 时间"));
        fields.put(prefix+"createdByName", new Field("TEXT", table+"created_by，经记录审计名称解析"));
        if (!prefix.equals("history.")) fields.put(prefix+"updatedByName", new Field("TEXT", table+"updated_by，经记录审计名称解析"));
    }

    /** DTO 绑定前检查原始提交字段，嵌套属性同样按操作白名单校验。 */
    static <T> T input(Kind kind, String operation, Map<String,Object> body, JsonMapper json, Class<T> type) {
        if (!of(kind).operations().get(operation).accepts(body,"")) throw invalid();
        try { return json.convertValue(body, type); }
        catch (IllegalArgumentException | tools.jackson.core.JacksonException ex) { throw invalid(); }
    }

    private static Rejection invalid() { return new Rejection(400,"MASTER_DATA_INPUT_INVALID"); }

    /** 仅保留声明的叶字段；分页计数由原授权查询产生。 */
    static Map<String,Object> page(Kind kind, String operation, List<?> rows, long total, JsonMapper json) {
        String prefix = operation.equals("readStatusHistory") ? "history." : "";
        Access access = of(kind).operations().get(operation);
        return Map.of("total",total,"rows",rows.stream().map(row -> {
            Map<?,?> values = json.convertValue(row, Map.class);
            return access.project(values,prefix);
        }).toList());
    }

    /** 地理树与标准目录沿用原分页信封；每种视图只读取自己的字段路径。 */
    static Object geography(Kind kind,Object value,JsonMapper json) {
        var access = of(kind).operations().get("list");
        if (value instanceof com.appnexus.masterdata.domain.geography.GeographyHierarchy.Page tree) {
            var rows = tree.rows().stream().map(row -> access.project(json.convertValue(row,Map.class),"tree.")).toList();
            return Map.of("parentCode",tree.parentCode(),"rows",rows,"total",tree.total());
        }
        if (value instanceof com.appnexus.masterdata.domain.geography.GeographyStandards.Page standard) {
            var rows = standard.rows().stream().map(row -> access.project(json.convertValue(row,Map.class),"standard.")).toList();
            return Map.of("rows",rows,"total",standard.total());
        }
        throw new IllegalStateException("地理列表响应类型不符合契约");
    }

}
