package com.appnexus.masterdata.adapter.web.masterdata;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes.Route;
import com.appnexus.masterdata.api.masterdata.MasterData.Kind;
import java.util.*;

/**
 * 地理及仓储主档共用的主档及状态历史字段路由声明；表和属性映射只来自固定 {@link Kind}。
 * <p>统一经 {@link ObjectFieldRoutes} 接入平台入参白名单拦截与多态返回变体（{@code TREE}/{@code STANDARDS}）投影，
 * 消除各控制器手写 JSON 校验与出参投影样板。
 */
final class MasterRecordFieldModel {
    /** 地理层级树返回变体名，仅适用于国别地区与行政区划列表接口。 */
    static final String VARIANT_TREE = "TREE";
    /** 标准地理目录返回变体名，仅适用于国别地区与行政区划列表接口。 */
    static final String VARIANT_STANDARDS = "STANDARDS";

    private MasterRecordFieldModel() {}

    private static final Map<Kind, ObjectFieldRoutes> ROUTES = Map.of(
            Kind.STORAGE_AREA, buildRoutes(Kind.STORAGE_AREA, StorageAreaController.class, "storage_area"),
            Kind.STORAGE_LOCATION, buildRoutes(Kind.STORAGE_LOCATION, StorageLocationController.class, "storage_location"),
            Kind.COUNTRY_REGION, buildRoutes(Kind.COUNTRY_REGION, CountryRegionController.class, "country_region"),
            Kind.SUBDIVISION, buildRoutes(Kind.SUBDIVISION, SubdivisionController.class, "subdivision"));

    /** @return 指定主档的唯一字段路由契约（含字段模型与真实控制器端点视图） */
    static ObjectFieldRoutes routes(Kind kind) {
        return Objects.requireNonNull(ROUTES.get(kind));
    }

    /** @return 指定主档的不可变字段模型 */
    static ObjectFieldModel of(Kind kind) {
        return routes(kind).model();
    }

    private static ObjectFieldRoutes buildRoutes(Kind kind, Class<?> controller, String historyMethod) {
        Map<String, Field> fields = new LinkedHashMap<>();
        String table = kind.table() + ".";
        fields.put("id", new Field("UUID", table + "id，服务端生成"));
        fields.put("tenantId", new Field("UUID", table + "tenant_id，可信租户"));
        fields.put("code", new Field("TEXT", table + "code，创建输入；修改时用于一致性检查"));
        fields.put("name", new Field("TEXT", table + "name，维护输入"));
        fields.put("enabled", new Field("BOOLEAN", table + "enabled，默认启用，由启停操作修改"));
        fields.put("version", new Field("LONG", table + "version，服务端递增，请求版本用于并发检查"));
        Set<String> writable = new LinkedHashSet<>(List.of("code", "name", "version"));
        Set<String> readable = new LinkedHashSet<>(List.of("id", "code", "name", "enabled", "version"));
        Set<String> listOutput = new LinkedHashSet<>(List.of("total", "rows.id", "rows.code", "rows.name", "rows.enabled", "rows.version"));
        for (String attribute : kind.fields()) {
            String key = "attributes." + attribute;
            fields.put(key, new Field("TEXT", table + kind.column(attribute) + "，经主数据规则校验的属性"));
            writable.add(key);
            readable.add(key);
            listOutput.add("rows." + key);
        }
        Map<String, Access> listVariants = new LinkedHashMap<>();
        if (kind == Kind.COUNTRY_REGION || kind == Kind.SUBDIVISION) {
            Set<String> treeOutput = new LinkedHashSet<>(List.of("parentCode", "total"));
            for (String key : List.of("code", "name", "originalName", "hierarchyCode", "parentCode", "parentHierarchyCode", "leaf")) {
                fields.put("tree." + key, new Field(key.equals("leaf") ? "BOOLEAN" : "TEXT",
                        "TenantGeography.children 由标准地理快照与可信租户地理主档计算 GeographyHierarchy.Node." + key));
                readable.add("tree." + key);
                treeOutput.add("rows." + key);
            }
            Set<String> standardsOutput = new LinkedHashSet<>(List.of("total"));
            for (String key : List.of("code", "name")) {
                fields.put("standard." + key, new Field("TEXT", "GeographyStandards.page 的标准快照 Entry." + key));
                readable.add("standard." + key);
                standardsOutput.add("rows." + key);
            }
            List<String> standardKeys = kind == Kind.COUNTRY_REGION ? List.of("alpha3Code", "numericCode")
                    : List.of("countryCode", "subdivisionType", "parentCode");
            for (String key : standardKeys) {
                fields.put("standard.attributes." + key, new Field("TEXT", "GeographyStandards 的标准快照属性 " + key));
                readable.add("standard.attributes." + key);
                standardsOutput.add("rows.attributes." + key);
            }
            fields.put("parentCodeName", new Field("TEXT", "授权地理名称解析读取 attributes.parentCode"));
            readable.add("parentCodeName");
            listOutput.add("rows.parentCodeName");
            if (kind == Kind.SUBDIVISION) {
                fields.put("countryCodeName", new Field("TEXT", "授权地理名称解析读取 attributes.countryCode"));
                readable.add("countryCodeName");
                listOutput.add("rows.countryCodeName");
            }
            listVariants.put(VARIANT_TREE, new Access(treeOutput, Set.of()));
            listVariants.put(VARIANT_STANDARDS, new Access(standardsOutput, Set.of()));
        }
        audit(fields, "audit.", table);
        for (String key : fields.keySet()) {
            if (key.startsWith("audit.")) {
                readable.add(key);
                listOutput.add("rows." + key);
            }
        }
        String history = "md_master_status_change.";
        fields.put("history.id", new Field("LONG", history + "id，数据库生成"));
        fields.put("history.tenantId", new Field("UUID", history + "tenant_id，可信租户"));
        fields.put("history.objectType", new Field("TEXT", history + "object_type，服务端固定对象类型"));
        fields.put("history.objectId", new Field("UUID", history + "object_id，授权后的目标档案"));
        fields.put("history.version", new Field("LONG", history + "to_version，成功变更后的版本"));
        fields.put("history.beforeEnabled", new Field("BOOLEAN", history + "before_enabled，更新前快照"));
        fields.put("history.afterEnabled", new Field("BOOLEAN", history + "after_enabled，更新后快照"));
        audit(fields, "history.", history);

        var historyReadable = Set.of("history.version", "history.beforeEnabled", "history.afterEnabled",
                "history.createdAt", "history.createdBy", "history.createdByName");
        var historyOutput = Set.of("total", "rows.version", "rows.beforeEnabled", "rows.afterEnabled",
                "rows.createdAt", "rows.createdBy", "rows.createdByName");
        var statusWritable = Set.of("enabled", "version");

        var model = new ObjectFieldModel(fields, Map.of(
                "list", new Access(readable, Set.of()),
                "create", new Access(Set.of("id"), writable),
                "update", new Access(Set.of(), writable),
                "setStatus", new Access(Set.of(), statusWritable),
                "readStatusHistory", new Access(historyReadable, Set.of())));

        String base = controller.getName();
        Map<String, Route> routes = new LinkedHashMap<>();
        routes.put(base + "#list", new Route("list", new Access(Set.of(), Set.of()), new Access(listOutput, Set.of()), listVariants));
        routes.put(base + "#create", new Route("create", new Access(Set.of(), writable), new Access(Set.of("id"), Set.of())));
        routes.put(base + "#update", new Route("update", new Access(Set.of(), writable), new Access(Set.of(), Set.of())));
        routes.put(base + "#setStatus", new Route("setStatus", new Access(Set.of(), statusWritable), new Access(Set.of(), Set.of())));
        routes.put(MasterStatusHistoryController.class.getName() + "#" + historyMethod,
                new Route("readStatusHistory", new Access(Set.of(), Set.of()), new Access(historyOutput, Set.of())));
        return ObjectFieldRoutes.of(kind.objectType, model, routes);
    }

    private static void audit(Map<String, Field> fields, String prefix, String table) {
        fields.put(prefix + "createdBy", new Field("UUID", table + "created_by，可信创建账号"));
        fields.put(prefix + "updatedBy", new Field("UUID", table + "updated_by，可信修改账号"));
        fields.put(prefix + "createdAt", new Field("TIMESTAMP", table + "created_at，数据库 UTC 时间"));
        fields.put(prefix + "updatedAt", new Field("TIMESTAMP", table + "updated_at，数据库 UTC 时间"));
        fields.put(prefix + "createdByName", new Field("TEXT", table + "created_by，经记录审计名称解析"));
        if (!prefix.equals("history.")) fields.put(prefix + "updatedByName", new Field("TEXT", table + "updated_by，经记录审计名称解析"));
    }
}
