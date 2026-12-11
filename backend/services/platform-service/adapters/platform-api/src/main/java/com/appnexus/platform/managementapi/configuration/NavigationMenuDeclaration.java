package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 导航菜单专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class NavigationMenuDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        Map<String,ObjectFieldModel.Field> fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("id","UUID","platform_menu.id，业务端口持久化记录"),
                field("parentId","UUID","platform_menu.parent_id，业务端口持久化记录"),
                field("type","TEXT","platform_menu.type，业务端口持久化记录"),
                field("code","TEXT","platform_menu.code，业务端口持久化记录"),
                field("titleZh","TEXT","platform_menu.title_zh，业务端口持久化记录"),
                field("titleEn","TEXT","platform_menu.title_en，业务端口持久化记录"),
                field("path","TEXT","platform_menu.route_path，业务端口持久化记录"),
                field("component","TEXT","platform_menu.component_key，业务端口持久化记录"),
                field("icon","TEXT","platform_menu.icon，业务端口持久化记录"),
                field("permission","TEXT","platform_menu.permission_code，业务端口持久化记录"),
                field("sortOrder","INTEGER","platform_menu.sort_order，业务端口持久化记录"),
                field("visible","BOOLEAN","platform_menu.visible，业务端口持久化记录"),
                field("enabled","BOOLEAN","platform_menu.enabled，业务端口持久化记录"),
                field("version","LONG","platform_menu.version，业务端口持久化记录"),
                field("audit.createdAt","TIMESTAMP","platform_menu.created_at，数据库 UTC 创建时间"),
                field("audit.updatedAt","TIMESTAMP","platform_menu.updated_at，数据库 UTC 修改时间"),
                field("scope","TEXT","platform_menu.scope_type，入口适用域；默认 PLATFORM，TENANT 要求有效租户成员，AUTHENTICATED 仅要求登录"),
                field("externalUrl","TEXT","platform_menu.external_url，外部链接 HTTP/HTTPS 绝对地址；默认 NULL，本地页面和目录不得填写，禁止凭据及脚本协议"),
                field("audit.createdBy","UUID","platform_menu.created_by，可信创建账号，历史未知保留空值"),
                field("audit.updatedBy","UUID","platform_menu.updated_by，可信修改账号，历史未知保留空值"),
                field("change.id","LONG","platform_menu_audit.id，业务端口持久化记录"),
                field("change.actorAccountId","UUID","platform_menu_audit.actor_account_id，业务端口持久化记录"),
                field("change.action","TEXT","platform_menu_audit.action，业务端口持久化记录"),
                field("change.menuId","UUID","platform_menu_audit.menu_id，业务端口持久化记录"),
                field("change.menuVersion","LONG","platform_menu_audit.menu_version，业务端口持久化记录"),
                field("change.occurredAt","TIMESTAMP","platform_menu_audit.occurred_at，业务端口持久化记录"),
                field("change.audit.createdBy","UUID","platform_menu_audit.created_by，可信创建账号，历史未知保留空值"),
                field("change.audit.createdAt","TIMESTAMP","platform_menu_audit.created_at，数据库 UTC 创建时间"),
                field("change.audit.updatedBy","UUID","platform_menu_audit.updated_by，可信修改账号，历史未知保留空值"),
                field("change.audit.updatedAt","TIMESTAMP","platform_menu_audit.updated_at，数据库 UTC 修改时间"),
                field("resource.menuId","UUID","platform_menu_resource.menu_id，平台菜单 UUID，必填；删除菜单时同步删除资源关联"),
                field("resource.resourceCode","TEXT","platform_menu_resource.resource_code，统一权限目录资源码，必填；不是 URL、表名或前端角色字符串"),
                field("resource.audit.createdBy","UUID","platform_menu_resource.created_by，可信创建账号，历史未知保留空值"),
                field("resource.audit.createdAt","TIMESTAMP","platform_menu_resource.created_at，数据库 UTC 创建时间"),
                field("resource.audit.updatedBy","UUID","platform_menu_resource.updated_by，可信修改账号，历史未知保留空值"),
                field("resource.audit.updatedAt","TIMESTAMP","platform_menu_resource.updated_at，数据库 UTC 修改时间"),
                field("resource.id","LONG","platform_menu_resource.id，数据库生成的记录主键")));
        fields.put("audit.createdByName",new ObjectFieldModel.Field("TEXT","platform_menu.created_by，授权审计名称解析"));
        fields.put("audit.updatedByName",new ObjectFieldModel.Field("TEXT","platform_menu.updated_by，授权审计名称解析"));
        for(String key:List.of("key","path","titleZh","titleEn","scope","permission","gate"))
            fields.put("page."+key,new ObjectFieldModel.Field("TEXT","NavigationPages.Page 的构建内页面契约："+key));
        fields.put("operations",new ObjectFieldModel.Field("TEXT_LIST","PageOperationCatalog.permissions 按页面键解析的操作权限编码"));
        fields.put("snapshot.tenantId",new ObjectFieldModel.Field("UUID","服务端会话选择并经租户成员目录复核的租户，可空"));
        fields.put("snapshot.contextVersion",new ObjectFieldModel.Field("LONG","服务端会话的租户上下文版本"));
        var command=Set.of("parentId","type","code","titleZh","titleEn","path","component","icon","permission","sortOrder","visible","enabled","scope","externalUrl");
        var update=new java.util.HashSet<>(command);update.add("version");
        var menu=new java.util.HashSet<>(update);menu.add("id");
        var list=new java.util.HashSet<>(menu);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var current=new java.util.HashSet<>(menu);current.addAll(Set.of("snapshot.tenantId","snapshot.contextVersion"));
        var pages=fields.keySet().stream().filter(key->key.startsWith("page.")).collect(java.util.stream.Collectors.toSet());
        var features=new java.util.HashSet<>(pages);features.add("operations");
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(list,Set.of()),
                "create",new ObjectFieldModel.Access(menu,command),"update",new ObjectFieldModel.Access(menu,update),
                "delete",new ObjectFieldModel.Access(Set.of(),Set.of("version")),"current",new ObjectFieldModel.Access(current,Set.of()),
                "pageOptions",new ObjectFieldModel.Access(pages,Set.of()),"features",new ObjectFieldModel.Access(features,Set.of())));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

        /** @return 已挂接到原页面及 API 的对象与操作契约 */
        @Override
        public Descriptor descriptor() {
                var access = new DataAccess("PLATFORM", List.of(
                                new DataResource("configuration.menu", "", "导航菜单", "Navigation menus", List.of())),
                                Map.of());
                return new Descriptor("NavigationMenu", "导航菜单", "Navigation Menu", "configuration", 2,
                                Category.CONFIGURATION, List.of(), List.of(
                                                operation("NavigationMenu", "features", "导航菜单：查看功能目录",
                                                                "Read menu configuration", "configuration.menu:read",
                                                                new PageOperation("platform/features",
                                                                                "/platform/features", "导航菜单：查看功能目录",
                                                                                "Read menu configuration", "GET",
                                                                                "/bff/platform/menus/features")),
                                                operation("NavigationMenu", "pageOptions", "导航菜单：查看页面目录",
                                                                "Read menu configuration", "configuration.menu:read",
                                                                new PageOperation("platform/menus", "/platform/menus",
                                                                                "导航菜单：查看页面目录",
                                                                                "Read menu configuration", "GET",
                                                                                "/bff/platform/menus/pages")),
                                                operation("NavigationMenu", "list", "导航菜单：查看列表",
                                                                "Read menu configuration", "configuration.menu:read",
                                                                new PageOperation("platform/menus", "/platform/menus",
                                                                                "导航菜单：查看列表", "Read menu configuration",
                                                                                "GET", "/bff/platform/menus")),
                                                operation("NavigationMenu", "create", "导航菜单：新增",
                                                                "Create menu configuration",
                                                                "configuration.menu:create",
                                                                new PageOperation("platform/menus", "/platform/menus",
                                                                                "导航菜单：新增", "Create menu configuration",
                                                                                "POST", "/bff/platform/menus")),
                                                operation("NavigationMenu", "update", "导航菜单：修改",
                                                                "Edit menus (including status)",
                                                                "configuration.menu:update",
                                                                new PageOperation("platform/menus", "/platform/menus",
                                                                                "导航菜单：修改",
                                                                                "Edit menus (including status)", "PUT",
                                                                                "/bff/platform/menus/{id}")),
                                                operation("NavigationMenu", "delete", "导航菜单：删除",
                                                                "Delete menu configuration",
                                                                "configuration.menu:delete",
                                                                new PageOperation("platform/menus", "/platform/menus",
                                                                                "导航菜单：删除", "Delete menu configuration",
                                                                                "DELETE", "/bff/platform/menus/{id}")),
                                                com.appnexus.contracts.businessobject.DedicatedOperations.operation(
                                                                "NavigationMenu", "current", "本人导航",
                                                                "Current navigation", "")),
                                access);
        }
}
