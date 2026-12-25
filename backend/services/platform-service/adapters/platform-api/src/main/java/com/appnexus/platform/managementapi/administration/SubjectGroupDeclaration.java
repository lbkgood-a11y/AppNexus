package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 租户用户组（批量授角色）唯一业务对象声明；操作复用租户角色授权管理权限。 */
@Component
public final class SubjectGroupDeclaration implements ObjectFieldRoutes.Provider {
    private static final ObjectFieldRoutes FIELD_ROUTES =
            ObjectFieldRoutes.load(SubjectGroupDeclaration.class, "SubjectGroup");

    @Override
    public ObjectFieldRoutes fieldRoutes() {
        return FIELD_ROUTES;
    }

    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("access.tenant.group", "", "租户用户组", "Tenant subject groups", List.of())), Map.of());
        return new Descriptor("SubjectGroup", "租户用户组", "Tenant Subject Group", "authorization", 1, Category.CONFIGURATION, List.of(), List.of(
                DedicatedOperations.operation("SubjectGroup", "list", "用户组：查看列表", "List subject groups", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：查看列表", "List subject groups", "GET", "/api/access/groups")),
                DedicatedOperations.operation("SubjectGroup", "read", "用户组：查看详情", "Read subject group", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：查看详情", "Read subject group", "GET", "/api/access/groups/{id}")),
                DedicatedOperations.operation("SubjectGroup", "create", "用户组：新增", "Create subject group", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：新增", "Create subject group", "POST", "/api/access/groups")),
                DedicatedOperations.operation("SubjectGroup", "update", "用户组：修改", "Update subject group", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：修改", "Update subject group", "PUT", "/api/access/groups/{id}")),
                DedicatedOperations.operation("SubjectGroup", "setStatus", "用户组：启停", "Enable or disable subject group", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：启停", "Enable or disable subject group", "PATCH", "/api/access/groups/{id}/status")),
                DedicatedOperations.operation("SubjectGroup", "delete", "用户组：删除", "Delete subject group", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：删除", "Delete subject group", "POST", "/api/access/groups/{id}/delete")),
                DedicatedOperations.operation("SubjectGroup", "replaceMembers", "用户组：维护成员", "Replace subject group members", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：维护成员", "Replace subject group members", "PUT", "/api/access/groups/{id}/members")),
                DedicatedOperations.operation("SubjectGroup", "replaceRoles", "用户组：批量授角色", "Replace subject group roles", "access.tenant.role:grant",
                        new PageOperation("roles/authorization", "/access/authorization", "用户组：批量授角色", "Replace subject group roles", "PUT", "/api/access/groups/{id}/roles"))
        ), access);
    }
}
