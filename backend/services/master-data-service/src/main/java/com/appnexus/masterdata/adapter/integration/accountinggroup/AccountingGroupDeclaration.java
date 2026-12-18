package com.appnexus.masterdata.adapter.integration.accountinggroup;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupManagement;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * AccountingGroup 的唯一业务对象声明与字段路由声明。
 * 统一绑定主数据目录、菜单操作、组织数据范围及全部物理表字段。
 */
@Component
public final class AccountingGroupDeclaration implements Provider, ObjectFieldRoutes.Provider {
    private static final String PATH = "/api/master-data/accounting-groups";
    private static final String RESOURCE = AccountingGroupManagement.RESOURCE;
    private static final ObjectFieldRoutes ROUTES =
            ObjectFieldRoutes.load(AccountingGroupDeclaration.class, AccountingGroupManagement.OBJECT);

    /** {@inheritDoc} */
    @Override
    public Optional<ObjectFieldModel> fieldModel() {
        return Optional.of(ROUTES.model());
    }

    /** {@inheritDoc} */
    @Override
    public ObjectFieldRoutes fieldRoutes() {
        return ROUTES;
    }

    /** {@inheritDoc} */
    @Override
    public Descriptor descriptor() {
        var operations = List.of(
                operation("list", "查询核算组", "Read accounting groups", "read", "GET", "",
                        "/selectable", "/default-for-department", "/{id}"),
                operation("organizationOptions", "查询所属组织候选", "Read organization options",
                        "read", "GET", "/organization-options"),
                operation("create", "新增核算组", "Create accounting group", "create", "POST", ""),
                operation("update", "修改核算组", "Update accounting group", "update", "PUT", "/{id}"),
                operation("move", "移动核算组", "Move accounting group", "update", "PUT", "/{id}/parent"),
                operation("setStatus", "启停核算组", "Change accounting group status",
                        "set_status", "PUT", "/{id}/status"),
                operation("readStatusHistory", "查看启停历史", "Read status history",
                        "read", "GET", "/{id}/status-history"),
                operation("listDepartments", "查看适用部门", "Read assigned departments",
                        "read", "GET", "/{id}/departments"),
                operation("assignDepartments", "维护适用部门", "Assign departments",
                        "assign_department", "PUT", "/{id}/departments"));

        var opScopes = operations.stream()
                .collect(Collectors.toMap(Operation::operationCode, ignored -> Set.of("ALL", "RULES")));

        var resource = new DataResource(RESOURCE, "", "核算组", "Accounting group", List.of());
        var dataAccess = new DataAccess("TENANT", List.of(resource), opScopes, List.of(
                new DataDimension("organizationId", "所属组织", "Organization", "UUID", Set.of("EQ", "IN"),
                        "ORGANIZATION", "",
                        Set.of("list", "organizationOptions", "create", "update", "move",
                                "setStatus", "readStatusHistory", "listDepartments", "assignDepartments"),
                        Set.of("CURRENT_ORGANIZATION", "CURRENT_ORGANIZATION_SUBTREE")),
                new DataDimension("code", "核算组编码", "Code", "TEXT", Set.of("EQ", "IN"), "TEXT", "",
                        Set.of("list")),
                new DataDimension("name", "核算组名称", "Name", "TEXT", Set.of("EQ", "IN"), "TEXT", "",
                        Set.of("list")),
                new DataDimension("createdBy", "创建人账号", "Created by", "UUID", Set.of("EQ"),
                        "ACCOUNT", "", Set.of("list"), Set.of("CURRENT_ACCOUNT"))))
                .withStandardCrud("organizationId",
                        Set.of("list", "create", "update", "move", "setStatus", "assignDepartments"));

        return new Descriptor(
                "AccountingGroup",
                "核算组管理",
                "Accounting groups",
                "master-data",
                10,
                Category.MASTER_DATA,
                List.of(),
                operations,
                dataAccess,
                List.of(new CodingField("code", "create", 64)));
    }

    private static Operation operation(String code, String nameZh, String nameEn,
                                       String action, String method, String suffix, String... extraSuffixes) {
        String id = "AccountingGroup." + code;
        var interaction = new InteractionContract(id, 1, "AccountingGroup", code,
                nameZh, nameEn, InteractionContract.Trigger.USER_ACTION, List.of());
        var page = page(method, suffix);
        var aliases = new java.util.ArrayList<OperationAlias>(extraSuffixes.length);
        for (int index = 0; index < extraSuffixes.length; index++) {
            aliases.add(new OperationAlias(id + "@entry" + (index + 1), page(method, extraSuffixes[index])));
        }
        return new Operation(code, nameZh, nameEn, RESOURCE + ":" + action, id, page, List.copyOf(aliases), interaction);
    }

    private static PageOperation page(String method, String suffix) {
        return new PageOperation("master-data/accounting-group", "/master-data/accounting-group",
                "核算组管理", "Accounting groups", method, PATH + suffix);
    }
}
