package com.appnexus.masterdata.application.accountinggroup;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.*;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupManagement;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.StatusHistory;
import com.appnexus.masterdata.application.accountinggroup.AccountingGroupRepository.*;
import com.appnexus.masterdata.application.masterdata.StatusHistoryQuery;
import com.appnexus.masterdata.domain.accountinggroup.AccountingGroupRules;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.*;

/**
 * 核算组应用服务；统一执行功能权限、行数据范围与部门/组织一致性校验。
 */
public class AccountingGroupService implements AccountingGroupManagement, AccountingGroupReferences {
    private static final int MAX_PAGE_SIZE = 200;
    private final AccessPlanning planning;
    private final com.appnexus.platform.authorization.RowAccessControl rowAccess;
    private final AccountingGroupRepository repository;
    private final DepartmentDirectory departments;
    private final StatusHistoryQuery statusHistory;

    /**
     * @param planning 统一访问计划引擎
     * @param rowAccess 公共行范围评估器
     * @param repository 核算组持久化仓储
     * @param departments 组织与部门目录端口
     * @param statusHistory 统一主数据启停历史查询
     */
    public AccountingGroupService(AccessPlanning planning,
                                  com.appnexus.platform.authorization.RowAccessControl rowAccess,
                                  AccountingGroupRepository repository,
                                  DepartmentDirectory departments, StatusHistoryQuery statusHistory) {
        this.planning = Objects.requireNonNull(planning);
        this.rowAccess = Objects.requireNonNull(rowAccess);
        this.repository = Objects.requireNonNull(repository);
        this.departments = Objects.requireNonNull(departments);
        this.statusHistory = Objects.requireNonNull(statusHistory);
    }

    /** {@inheritDoc} */
    @Override
    public Page list(VerifiedTenantContext context, String parentId, boolean rootOnly,
                     String keyword, Boolean enabled, int page, int size) {
        AccessPlan plan = authorize(context, "read");
        int normalizedPage = Math.max(1, page);
        int normalizedSize = Math.clamp(size <= 0 ? 50 : size, 1, MAX_PAGE_SIZE);
        String cleanKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        UUID parsedParent = cleanKeyword == null && !rootOnly
                ? parseOptionalUuid(parentId, "上级核算组") : null;
        String parentKey = parsedParent == null ? null : parsedParent.toString();

        var treeIndex = repository.visibleTreeIndex(plan);
        List<RawGroup> matched = cleanKeyword != null
                ? searchWithVisibleAncestors(treeIndex, cleanKeyword, enabled)
                : repository.listVisible(plan, parentKey, rootOnly, null, enabled);

        long total = matched.size();
        int from = Math.min((normalizedPage - 1) * normalizedSize, matched.size());
        int to = Math.min(from + normalizedSize, matched.size());
        var slice = matched.subList(from, to);

        var orgIds = slice.stream().map(RawGroup::organizationId).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        var orgNames = departments.displayOrganizations(context, orgIds);
        var records = slice.stream().map(g -> toRecord(g, treeIndex, orgNames, List.of())).toList();
        return new Page(records, total, normalizedPage, normalizedSize);
    }

    /** {@inheritDoc} */
    @Override
    public GroupView read(VerifiedTenantContext context, String id) {
        AccessPlan plan = authorize(context, "read");
        UUID groupId = parseRequiredUuid(id, "核算组");
        var raw = repository.findVisible(plan, groupId)
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        var treeIndex = repository.visibleTreeIndex(plan);
        List<DepartmentLink> deptLinks = resolveVisibleDepartments(context, plan, groupId);
        var orgNames = departments.displayOrganizations(context, Set.of(raw.organizationId()));
        return toRecord(raw, treeIndex, orgNames, deptLinks);
    }

    /** {@inheritDoc} */
    @Override
    public GroupView create(VerifiedTenantContext context, CreateInput input) {
        if (input == null) {
            throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
        }
        AccessPlan plan = authorize(context, "create");
        try {
            String code = AccountingGroupRules.requireCode(input.code());
            String name = AccountingGroupRules.requireName(input.name());
            String remarks = AccountingGroupRules.normalizeRemarks(input.remarks());
            UUID parentId = AccountingGroupRules.parseOptionalUuid(input.parentId(), "上级核算组");
            UUID organizationId = AccountingGroupRules.parseRequiredUuid(input.organizationId(), "所属组织");
            if (!departments.isOrganizationEnabled(context, organizationId)) {
                throw new Rejection(400, "ACCOUNTING_GROUP_ORGANIZATION_UNAVAILABLE");
            }
            var created = repository.create(plan, parentId, code, name, organizationId, remarks);
            var treeIndex = safeVisibleTreeIndex(context);
            var orgNames = departments.displayOrganizations(context, Set.of(created.organizationId()));
            return toRecord(created, treeIndex, orgNames, List.of());
        } catch (AccountingGroupRules.Violation v) {
            throw new Rejection(v.status(), v.code());
        }
    }

    /** {@inheritDoc} */
    @Override
    public GroupView update(VerifiedTenantContext context, String id, UpdateInput input) {
        if (input == null || input.version() == null || input.version() < 0) {
            throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
        }
        AccessPlan plan = authorize(context, "update");
        try {
            UUID groupId = AccountingGroupRules.parseRequiredUuid(id, "核算组");
            String name = AccountingGroupRules.requireName(input.name());
            String remarks = AccountingGroupRules.normalizeRemarks(input.remarks());
            UUID parentId = AccountingGroupRules.parseOptionalUuid(input.parentId(), "上级核算组");
            UUID organizationId = AccountingGroupRules.parseRequiredUuid(input.organizationId(), "所属组织");
            if (!departments.isOrganizationEnabled(context, organizationId)) {
                throw new Rejection(400, "ACCOUNTING_GROUP_ORGANIZATION_UNAVAILABLE");
            }
            var updated = repository.update(plan, groupId, parentId, name, organizationId, remarks, input.version());
            var treeIndex = safeVisibleTreeIndex(context);
            var orgNames = departments.displayOrganizations(context, Set.of(updated.organizationId()));
            List<DepartmentLink> deptLinks = List.of();
            return toRecord(updated, treeIndex, orgNames, deptLinks);
        } catch (AccountingGroupRules.Violation v) {
            throw new Rejection(v.status(), v.code());
        }
    }

    /** {@inheritDoc} */
    @Override
    public GroupView move(VerifiedTenantContext context, String id, MoveInput input) {
        if (input == null || input.version() == null || input.version() < 0) {
            throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
        }
        AccessPlan plan = authorize(context, "update");
        UUID groupId = parseRequiredUuid(id, "核算组");
        UUID parentId = parseOptionalUuid(input.parentId(), "上级核算组");
        var current = repository.findVisible(authorize(context, "read"), groupId)
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        if (!departments.isOrganizationEnabled(context, current.organizationId())) {
            throw new Rejection(400, "ACCOUNTING_GROUP_ORGANIZATION_UNAVAILABLE");
        }
        var updated = repository.update(plan, groupId, parentId, current.name(),
                current.organizationId(), current.remarks(), input.version());
        var treeIndex = safeVisibleTreeIndex(context);
        var orgNames = departments.displayOrganizations(context, Set.of(updated.organizationId()));
        return toRecord(updated, treeIndex, orgNames, List.of());
    }

    /** {@inheritDoc} */
    @Override
    public List<OrganizationOption> organizationOptions(VerifiedTenantContext context, String action) {
        authorize(context, "read");
        String targetAction = "create".equals(action) || "update".equals(action) ? action : "read";
        AccessPlan targetPlan = authorize(context, targetAction);
        var orgRange = rowAccess.organizationRange(targetPlan, "organizationId");
        return departments.listEnabledOrganizations(context).stream()
                .filter(org -> orgRange.all() || orgRange.ids().contains(org.id()))
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public GroupView setStatus(VerifiedTenantContext context, String id, StatusInput input) {
        if (input == null || input.enabled() == null || input.version() == null || input.version() < 0) {
            throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
        }
        AccessPlan plan = authorize(context, "set_status");
        UUID groupId = parseRequiredUuid(id, "核算组");
        var updated = repository.setStatus(plan, groupId, input.enabled(), input.version());
        var treeIndex = safeVisibleTreeIndex(context);
        var orgNames = departments.displayOrganizations(context, Set.of(updated.organizationId()));
        return toRecord(updated, treeIndex, orgNames, List.of());
    }

    /** {@inheritDoc} */
    @Override
    public List<DepartmentLink> listDepartments(VerifiedTenantContext context, String id) {
        AccessPlan plan = authorize(context, "read");
        UUID groupId = parseRequiredUuid(id, "核算组");
        repository.findVisible(plan, groupId)
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        return resolveVisibleDepartments(context, plan, groupId);
    }

    /** {@inheritDoc} */
    @Override
    public GroupView assignDepartments(VerifiedTenantContext context, String id, AssignDepartmentsInput input) {
        if (input == null || input.version() == null || input.version() < 0 || input.departments() == null) {
            throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
        }
        AccessPlan plan = authorize(context, "assign_department");
        UUID groupId = parseRequiredUuid(id, "核算组");

        var desired = new LinkedHashMap<UUID, Boolean>();
        for (var item : input.departments()) {
            if (item == null) {
                throw new Rejection(400, "ACCOUNTING_GROUP_INVALID");
            }
            UUID deptId = parseRequiredUuid(item.departmentId(), "适用部门");
            if (desired.containsKey(deptId)) {
                throw new Rejection(400, "ACCOUNTING_GROUP_DEPARTMENT_DUPLICATE");
            }
            desired.put(deptId, Boolean.TRUE.equals(item.isDefault()));
        }

        // 先校验操作者对提交的目标部门均有组织读取权限且部门处于启用状态。
        var existing = repository.listDepartments(plan, groupId);
        var allCheckIds = new LinkedHashSet<UUID>(desired.keySet());
        existing.forEach(e -> allCheckIds.add(e.departmentId()));

        Map<UUID, DepartmentDirectory.OrgInfo> visibleOrgs;
        try {
            visibleOrgs = allCheckIds.isEmpty() ? Map.of() : departments.readableOrganizations(context, allCheckIds);
        } catch (SecurityException denied) {
            throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
        }
        for (UUID requestedDept : desired.keySet()) {
            var org = visibleOrgs.get(requestedDept);
            if (org == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            if (!org.enabled()) {
                throw new Rejection(400, "ACCOUNTING_GROUP_DEPARTMENT_DISABLED");
            }
        }

        var visibleExistingDeptIds = existing.stream()
                .map(RawDepartment::departmentId)
                .filter(visibleOrgs::containsKey)
                .collect(java.util.stream.Collectors.toSet());

        var saved = repository.assignDepartments(plan, groupId, input.version(), desired, visibleExistingDeptIds);
        var readPlan = authorize(context, "read"); // 仅使用 read 计划返回提交后对操作者可见的核算组及部门集合
        var links = saved.stream()
                .filter(d -> visibleOrgs.containsKey(d.departmentId()) || desired.containsKey(d.departmentId()))
                .map(d -> {
                    var info = visibleOrgs.get(d.departmentId());
                    return new DepartmentLink(d.departmentId().toString(),
                            info == null ? "" : info.code(),
                            info == null ? "" : info.name(),
                            info != null && info.enabled(),
                            d.isDefault());
                }).toList();
        var raw = repository.findVisible(readPlan, groupId)
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        var treeIndex = repository.visibleTreeIndex(readPlan);
        var orgNames = departments.displayOrganizations(context, Set.of(raw.organizationId()));
        return toRecord(raw, treeIndex, orgNames, links);
    }

    /** {@inheritDoc} */
    @Override
    public StatusHistory.Page readStatusHistory(VerifiedTenantContext context, String id, int page, int size) {
        AccessPlan plan = authorize(context, "read");
        UUID groupId = parseRequiredUuid(id, "核算组");
        repository.findVisible(plan, groupId)
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        try {
            return statusHistory.list(context, StatusHistory.Subject.ACCOUNTING_GROUP, groupId.toString(), page, size);
        } catch (com.appnexus.masterdata.api.masterdata.MasterData.Rejection rejection) {
            throw new Rejection(rejection.status(), rejection.code());
        }
    }

    /** {@inheritDoc} */
    @Override
    public SelectablePage selectablePage(VerifiedTenantContext context, String keyword, String departmentId, int page, int size) {
        AccessPlan plan = authorize(context, "read");
        int normalizedPage = Math.max(1, page);
        int normalizedSize = Math.clamp(size <= 0 ? 50 : size, 1, MAX_PAGE_SIZE);
        String cleanKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        UUID deptUuid = parseOptionalUuid(departmentId, "部门");
        if (deptUuid != null && !departments.isOrganizationEnabled(context, deptUuid)) {
            return new SelectablePage(List.of(), 0, normalizedPage, normalizedSize);
        }
        String deptStr = deptUuid == null ? null : deptUuid.toString();
        long total = repository.countSelectable(plan, cleanKeyword, deptStr);
        var rows = repository.querySelectable(plan, cleanKeyword, deptStr,
                (normalizedPage - 1) * normalizedSize, normalizedSize);
        var orgIds = rows.stream().map(r -> r.group().organizationId()).filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        var orgNames = departments.displayOrganizations(context, orgIds);
        var items = rows.stream().map(row -> {
            var g = row.group();
            var org = orgNames.get(g.organizationId());
            return new SelectableOption(g.id().toString(), g.code(), g.name(), g.organizationId().toString(),
                    org == null ? null : org.name(), g.parentId() == null ? null : g.parentId().toString(),
                    row.path(), row.leaf(), g.version(), row.departmentLinked(), row.departmentDefault());
        }).toList();
        return new SelectablePage(items, total, normalizedPage, normalizedSize);
    }

    /** {@inheritDoc} */
    @Override
    public void requireSelectable(VerifiedTenantContext context, Collection<String> ids, String departmentId) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        AccessPlan plan;
        try {
            plan = authorize(context, "read");
        } catch (Rejection | SecurityException denied) {
            throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
        }
        var cleanIds = new LinkedHashSet<String>();
        for (String raw : ids) {
            if (raw == null || raw.isBlank()) {
                throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
            }
            try {
                cleanIds.add(UUID.fromString(raw.trim()).toString());
            } catch (IllegalArgumentException invalid) {
                throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
            }
        }
        UUID deptUuid = null;
        if (departmentId != null && !departmentId.isBlank()) {
            try {
                deptUuid = UUID.fromString(departmentId.trim());
            } catch (IllegalArgumentException invalid) {
                throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
            }
            if (!departments.isOrganizationEnabled(context, deptUuid)) {
                throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
            }
        }
        if (!repository.areAllSelectable(plan, cleanIds, deptUuid == null ? null : deptUuid.toString())) {
            throw new Rejection(403, "ACCOUNTING_GROUP_UNAVAILABLE");
        }
    }

    /** {@inheritDoc} */
    @Override
    public List<Option> selectable(VerifiedTenantContext context, String keyword, String departmentId, int page, int size) {
        AccessPlan plan = authorize(context, "read");
        int normalizedPage = Math.max(1, page);
        int normalizedSize = Math.clamp(size <= 0 ? 50 : size, 1, MAX_PAGE_SIZE);
        String cleanKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        UUID deptUuid = parseOptionalUuid(departmentId, "部门");
        if (deptUuid != null && !departments.isOrganizationEnabled(context, deptUuid)) {
            return List.of();
        }
        String deptStr = deptUuid == null ? null : deptUuid.toString();
        return repository.querySelectable(plan, cleanKeyword, deptStr,
                (normalizedPage - 1) * normalizedSize, normalizedSize)
                .stream()
                .map(row -> new Option(toReference(row.group(), row.path(), row.leaf()),
                        row.departmentLinked(), row.departmentDefault()))
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public Optional<Reference> defaultForDepartment(VerifiedTenantContext context, String departmentId) {
        UUID deptUuid = parseOptionalUuid(departmentId, "部门");
        if (deptUuid == null || !departments.isOrganizationEnabled(context, deptUuid)) {
            return Optional.empty();
        }
        AccessPlan plan;
        try {
            plan = authorize(context, "read");
        } catch (Rejection | SecurityException denied) {
            return Optional.empty();
        }
        var found = repository.findDefaultForDepartment(plan, deptUuid.toString());
        if (found.isEmpty()) {
            return Optional.empty();
        }
        var treeIndex = repository.visibleTreeIndex(plan);
        var g = found.get();
        return Optional.of(toReference(g, buildPath(g, treeIndex), !g.hasChildren()));
    }

    private List<DepartmentLink> resolveVisibleDepartments(VerifiedTenantContext context, AccessPlan plan, UUID groupId) {
        var links = repository.listDepartments(plan, groupId);
        if (links.isEmpty()) {
            return List.of();
        }
        var deptIds = links.stream().map(RawDepartment::departmentId).toList();
        Map<UUID, DepartmentDirectory.OrgInfo> visibleOrgs;
        try {
            visibleOrgs = departments.readableOrganizations(context, deptIds);
        } catch (SecurityException denied) {
            return List.of();
        }
        return links.stream()
                .filter(link -> visibleOrgs.containsKey(link.departmentId()))
                .map(link -> {
                    var info = visibleOrgs.get(link.departmentId());
                    return new DepartmentLink(link.departmentId().toString(), info.code(), info.name(),
                            info.enabled(), link.isDefault());
                })
                .toList();
    }

    private List<RawGroup> searchWithVisibleAncestors(Map<UUID, RawGroup> treeIndex, String keyword, Boolean enabled) {
        String lower = keyword.toLowerCase(Locale.ROOT);
        var matchedIds = new LinkedHashSet<UUID>();
        for (var group : treeIndex.values()) {
            boolean matchesKeyword = (group.code() != null && group.code().toLowerCase(Locale.ROOT).contains(lower))
                    || (group.name() != null && group.name().toLowerCase(Locale.ROOT).contains(lower));
            boolean matchesStatus = enabled == null || group.enabled() == enabled;
            if (matchesKeyword && matchesStatus) {
                UUID cursor = group.id();
                while (cursor != null && treeIndex.containsKey(cursor)) {
                    matchedIds.add(cursor);
                    cursor = treeIndex.get(cursor).parentId();
                }
            }
        }
        return treeIndex.values().stream()
                .filter(g -> matchedIds.contains(g.id()))
                .sorted(Comparator.comparingInt(RawGroup::depth).thenComparing(RawGroup::code))
                .toList();
    }

    private static GroupView toRecord(RawGroup group, Map<UUID, RawGroup> treeIndex,
                                      Map<UUID, DepartmentDirectory.OrgInfo> orgNames,
                                      List<DepartmentLink> departments) {
        boolean parentVisible = group.parentId() == null || treeIndex.containsKey(group.parentId());
        String path = buildPath(group, treeIndex);
        var org = orgNames.get(group.organizationId());
        return new GroupView(group.id().toString(),
                group.parentId() == null ? null : group.parentId().toString(),
                group.depth(), group.code(), group.name(),
                group.organizationId().toString(), org == null ? null : org.name(),
                group.remarks(), group.enabled(), group.version(), path,
                !group.hasChildren(), group.hasChildren(), parentVisible, departments);
    }

    private static Reference toReference(RawGroup group, String path, boolean leaf) {
        return new Reference(group.id(), group.code(), group.name(), group.organizationId(),
                group.parentId(), path, leaf, group.version());
    }

    private static String buildPath(RawGroup group, Map<UUID, RawGroup> treeIndex) {
        var names = new LinkedList<String>();
        var seen = new HashSet<UUID>();
        UUID cursor = group.id();
        while (cursor != null && seen.add(cursor)) {
            RawGroup node = cursor.equals(group.id()) ? group : treeIndex.get(cursor);
            if (node == null) {
                break;
            }
            names.addFirst(node.name());
            cursor = node.parentId();
        }
        return AccountingGroupRules.buildPath(names);
    }

    private Map<UUID, RawGroup> safeVisibleTreeIndex(VerifiedTenantContext context) {
        try {
            return repository.visibleTreeIndex(authorize(context, "read"));
        } catch (Rejection | SecurityException denied) {
            return Map.of();
        }
    }

    private AccessPlan authorize(VerifiedTenantContext context, String action) {
        var subject = new AccessAuthorization.Subject(context.accountId(), context.tenantId(),
                context.memberId(), context.personId(), context.organizationId());
        return planning.plan(subject, RESOURCE + ":" + action, RESOURCE);
    }

    private static UUID parseOptionalUuid(String raw, String label) {
        try {
            return AccountingGroupRules.parseOptionalUuid(raw, label);
        } catch (AccountingGroupRules.Violation v) {
            throw new Rejection(v.status(), v.code());
        }
    }

    private static UUID parseRequiredUuid(String raw, String label) {
        try {
            return AccountingGroupRules.parseRequiredUuid(raw, label);
        } catch (AccountingGroupRules.Violation v) {
            throw new Rejection(v.status(), v.code());
        }
    }
}
