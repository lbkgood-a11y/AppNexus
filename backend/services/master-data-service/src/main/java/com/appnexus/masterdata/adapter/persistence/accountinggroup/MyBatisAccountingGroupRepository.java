package com.appnexus.masterdata.adapter.persistence.accountinggroup;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.masterdata.adapter.persistence.MasterStatusHistoryMapper;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupManagement;
import com.appnexus.masterdata.api.masterdata.StatusHistory;
import com.appnexus.masterdata.application.accountinggroup.AccountingGroupRepository;
import com.appnexus.masterdata.domain.accountinggroup.AccountingGroupRules;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.DataAccessDeclaration;
import com.appnexus.platform.authorization.DataGrantRules;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import java.nio.ByteBuffer;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 核算组 MyBatis 持久化适配器；统一执行行范围编译、写事务锁定、树深度维护及启停历史记录。
 */
public class MyBatisAccountingGroupRepository implements AccountingGroupRepository, DataAccessDeclaration.Executor {
    private static final RowAccessControl.Column ID_COL =
            new RowAccessControl.Column("g.id", DataGrantRules.ValueType.UUID);
    private static final RowAccessControl.Column ORG_COL =
            new RowAccessControl.Column("g.organization_id", DataGrantRules.ValueType.UUID);
    private static final RowAccessControl.Mapping GROUP_MAPPING = new RowAccessControl.Mapping(
            AccountingGroupManagement.RESOURCE, ID_COL, ORG_COL,
            Map.of(
                    "organizationId", ORG_COL,
                    "code", new RowAccessControl.Column("g.code", DataGrantRules.ValueType.TEXT),
                    "name", new RowAccessControl.Column("g.name", DataGrantRules.ValueType.TEXT),
                    "createdBy", new RowAccessControl.Column("g.created_by", DataGrantRules.ValueType.UUID)));

    private final AccountingGroupMapper mapper;
    private final MasterStatusHistoryMapper statusHistory;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;
    private final TransactionTemplate transaction;

    /**
     * @param mapper 核算组 SQL 映射
     * @param statusHistory 公共启停历史映射
     * @param access 统一行范围编译器
     * @param gate 同事务写许可门禁
     * @param transactionManager 同数据源事务管理器
     */
    public MyBatisAccountingGroupRepository(AccountingGroupMapper mapper,
                                          MasterStatusHistoryMapper statusHistory,
                                          RowAccessControl access,
                                          ScopedWriteGate gate,
                                          PlatformTransactionManager transactionManager) {
        this.mapper = Objects.requireNonNull(mapper);
        this.statusHistory = Objects.requireNonNull(statusHistory);
        this.access = Objects.requireNonNull(access);
        this.gate = Objects.requireNonNull(gate);
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactionManager));
    }

    /** {@inheritDoc} */
    @Override
    public Set<String> enforcedResources() {
        return Set.of(AccountingGroupManagement.RESOURCE);
    }

    /** {@inheritDoc} */
    @Override
    public List<RawGroup> listVisible(AccessPlan plan, String parentId, boolean rootOnly,
                                      String keyword, Boolean enabled) {
        return mapper.listVisible(verifiedTenant(plan), parentId, rootOnly, enabled, predicate(plan))
                .stream().map(MyBatisAccountingGroupRepository::toRawGroup).toList();
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, RawGroup> visibleTreeIndex(AccessPlan plan) {
        var index = new LinkedHashMap<UUID, RawGroup>();
        for (var row : mapper.allVisibleTree(verifiedTenant(plan), predicate(plan))) {
            RawGroup g = toRawGroup(row);
            index.put(g.id(), g);
        }
        return index;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<RawGroup> findVisible(AccessPlan plan, UUID id) {
        var row = mapper.findVisible(verifiedTenant(plan), id.toString(), predicate(plan));
        return Optional.ofNullable(row).map(MyBatisAccountingGroupRepository::toRawGroup);
    }

    /** {@inheritDoc} */
    @Override
    public List<RawDepartment> listDepartments(AccessPlan plan, UUID id) {
        return mapper.listDepartments(verifiedTenant(plan), id.toString(), predicate(plan))
                .stream()
                .map(r -> new RawDepartment(uuid(r.get("id")), uuid(r.get("departmentId")), bool(r.get("isDefault"))))
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<SelectableRow> querySelectable(AccessPlan readPlan, String keyword, String departmentId,
                                               int offset, int size) {
        var rows = mapper.querySelectable(verifiedTenant(readPlan), keyword, departmentId, offset, size, predicate(readPlan));
        var treeIndex = visibleTreeIndex(readPlan);
        return rows.stream().map(row -> {
            RawGroup group = toRawGroup(row);
            return new SelectableRow(group, buildPath(group, treeIndex), !group.hasChildren(),
                    bool(row.get("departmentLinked")), bool(row.get("departmentDefault")));
        }).toList();
    }

    /** {@inheritDoc} */
    @Override
    public long countSelectable(AccessPlan readPlan, String keyword, String departmentId) {
        return mapper.countSelectable(verifiedTenant(readPlan), keyword, departmentId, predicate(readPlan));
    }

    /** {@inheritDoc} */
    @Override
    public Optional<RawGroup> findDefaultForDepartment(AccessPlan readPlan, String departmentId) {
        var row = mapper.findDefaultForDepartment(verifiedTenant(readPlan), departmentId, predicate(readPlan));
        return Optional.ofNullable(row).map(MyBatisAccountingGroupRepository::toRawGroup);
    }

    /** {@inheritDoc} */
    @Override
    public boolean areAllSelectable(AccessPlan readPlan, Collection<String> ids, String departmentId) {
        if (ids.isEmpty()) {
            return true;
        }
        var unique = List.copyOf(new LinkedHashSet<>(ids));
        return mapper.countSelectableByIds(verifiedTenant(readPlan), unique, departmentId, predicate(readPlan)) == unique.size();
    }

    /** {@inheritDoc} */
    @Override
    public RawGroup create(AccessPlan plan, UUID parentId, String code, String name, UUID organizationId, String remarks) {
        return transaction.execute(status -> {
            byte[] vTenant = verifiedTenant(plan);
            String tenant = tenant(plan);
            String actor = actor(plan);
            UUID id = UUID.randomUUID();
            gate.authorize(plan, id, organizationId);
            gate.authorizeServiceOperation(plan.subject().tenantId(), "masterdata.accountinggroup:tree-lock",
                    List.of(tenant), () -> true);

            var treeMeta = loadTreeMeta(vTenant, tenant);
            String parentStr = parentId == null ? null : parentId.toString();
            if (parentStr != null) {
                var parentRow = treeMeta.get(parentStr);
                if (parentRow == null) {
                    throw new Rejection(400, "ACCOUNTING_GROUP_PARENT_NOT_FOUND");
                }
                if (!bool(parentRow.get("enabled"))) {
                    throw new Rejection(409, "ACCOUNTING_GROUP_PARENT_DISABLED");
                }
            }
            int depth = computeDepth(null, parentStr, treeMeta, 0);
            try {
                mapper.insertGroup(vTenant, id.toString(), parentStr, depth, code, name,
                        organizationId.toString(), remarks, actor);
            } catch (DuplicateKeyException duplicated) {
                throw new Rejection(409, "ACCOUNTING_GROUP_CODE_DUPLICATED");
            }
            if (mapper.verifyScope(vTenant, id.toString(), predicate(plan)) == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            return new RawGroup(id, parentId, depth, code, name, organizationId, remarks, true, 0L, false);
        });
    }

    /** {@inheritDoc} */
    @Override
    public RawGroup update(AccessPlan plan, UUID id, UUID parentId, String name, UUID organizationId,
                           String remarks, long version) {
        return transaction.execute(status -> {
            byte[] vTenant = verifiedTenant(plan);
            String tenant = tenant(plan);
            String actor = actor(plan);
            gate.authorize(plan, id);
            gate.authorizeServiceOperation(plan.subject().tenantId(), "masterdata.accountinggroup:tree-lock",
                    List.of(tenant), () -> true);

            var treeMeta = loadTreeMeta(vTenant, tenant);
            var locked = mapper.lockTarget(vTenant, id.toString(), predicate(plan));
            if (locked == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            RawGroup current = toRawGroup(locked);
            String parentStr = parentId == null ? null : parentId.toString();
            if (parentStr != null) {
                var parentRow = treeMeta.get(parentStr);
                if (parentRow == null) {
                    throw new Rejection(400, "ACCOUNTING_GROUP_PARENT_NOT_FOUND");
                }
                if (current.enabled() && !bool(parentRow.get("enabled"))) {
                    throw new Rejection(409, "ACCOUNTING_GROUP_PARENT_DISABLED");
                }
            }
            var descendants = descendants(id.toString(), treeMeta);
            int maxSubtreeOffset = descendants.stream().mapToInt(Descendant::offset).max().orElse(0);
            int newDepth = computeDepth(id.toString(), parentStr, treeMeta, maxSubtreeOffset);

            if (mapper.updateGroup(vTenant, id.toString(), parentStr, newDepth, name,
                    organizationId.toString(), remarks, version, actor) != 1) {
                throw new Rejection(409, "ACCOUNTING_GROUP_VERSION_CONFLICT");
            }
            for (Descendant desc : descendants) {
                mapper.updateNodeDepth(vTenant, id.toString(), desc.id(), newDepth + desc.offset(), actor);
            }
            if (mapper.verifyScope(vTenant, id.toString(), predicate(plan)) == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            return new RawGroup(id, parentId, newDepth, current.code(), name, organizationId, remarks,
                    current.enabled(), version + 1, !descendants.isEmpty());
        });
    }

    /** {@inheritDoc} */
    @Override
    public RawGroup setStatus(AccessPlan plan, UUID id, boolean enabled, long version) {
        return transaction.execute(status -> {
            byte[] vTenant = verifiedTenant(plan);
            String tenant = tenant(plan);
            String actor = actor(plan);
            gate.authorize(plan, id);
            gate.authorizeServiceOperation(plan.subject().tenantId(), "masterdata.accountinggroup:tree-lock",
                    List.of(tenant), () -> true);

            var treeMeta = loadTreeMeta(vTenant, tenant);
            var locked = mapper.lockTarget(vTenant, id.toString(), predicate(plan));
            if (locked == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            RawGroup current = toRawGroup(locked);
            if (current.version() != version) {
                throw new Rejection(409, "ACCOUNTING_GROUP_VERSION_CONFLICT");
            }
            if (current.enabled() == enabled) {
                throw new Rejection(409, "ACCOUNTING_GROUP_STATUS_UNCHANGED");
            }
            if (enabled && current.parentId() != null) {
                var parentRow = treeMeta.get(current.parentId().toString());
                if (parentRow == null || !bool(parentRow.get("enabled"))) {
                    throw new Rejection(409, "ACCOUNTING_GROUP_PARENT_DISABLED");
                }
            }
            if (!enabled) {
                boolean hasEnabledChild = treeMeta.values().stream()
                        .anyMatch(row -> id.toString().equals(row.get("parentId")) && bool(row.get("enabled")));
                if (hasEnabledChild) {
                    throw new Rejection(409, "ACCOUNTING_GROUP_HAS_ENABLED_CHILDREN");
                }
            }
            if (mapper.updateStatus(vTenant, id.toString(), enabled, version, actor) != 1) {
                throw new Rejection(409, "ACCOUNTING_GROUP_VERSION_CONFLICT");
            }
            statusHistory.append(tenant, StatusHistory.Subject.ACCOUNTING_GROUP.code, id.toString(), version, enabled, actor);
            return new RawGroup(current.id(), current.parentId(), current.depth(), current.code(), current.name(),
                    current.organizationId(), current.remarks(), enabled, version + 1, current.hasChildren());
        });
    }

    /** {@inheritDoc} */
    @Override
    public List<RawDepartment> assignDepartments(AccessPlan plan, UUID id, long version,
                                                   Map<UUID, Boolean> visibleDesiredDepartments,
                                                   Collection<UUID> protectedScopeDepartmentIds) {
        return transaction.execute(status -> {
            byte[] vTenant = verifiedTenant(plan);
            String actor = actor(plan);
            gate.authorize(plan, id);
            var locked = mapper.lockTarget(vTenant, id.toString(), predicate(plan));
            if (locked == null) {
                throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
            }
            if (num(locked.get("version")) != version) {
                throw new Rejection(409, "ACCOUNTING_GROUP_VERSION_CONFLICT");
            }
            if (!protectedScopeDepartmentIds.isEmpty()) {
                var toDelete = protectedScopeDepartmentIds.stream().map(UUID::toString).toList();
                mapper.deleteDepartmentsByIds(vTenant, id.toString(), toDelete);
            }
            for (var entry : visibleDesiredDepartments.entrySet()) {
                String deptId = entry.getKey().toString();
                boolean isDefault = Boolean.TRUE.equals(entry.getValue());
                if (isDefault) {
                    mapper.clearOtherDefault(vTenant, id.toString(), deptId, actor);
                }
                mapper.insertDepartment(vTenant, UUID.randomUUID().toString(), id.toString(), deptId, isDefault, actor);
            }
            if (mapper.touchVersion(vTenant, id.toString(), version, actor) != 1) {
                throw new Rejection(409, "ACCOUNTING_GROUP_VERSION_CONFLICT");
            }
            return listDepartments(plan, id);
        });
    }

    private Map<String, Map<String, Object>> loadTreeMeta(byte[] vTenant, String tenantKey) {
        var meta = new LinkedHashMap<String, Map<String, Object>>();
        for (var row : mapper.lockTreeMeta(vTenant, tenantKey)) {
            meta.put((String) row.get("id"), row);
        }
        return meta;
    }

    private static int computeDepth(String nodeId, String targetParentId,
                                    Map<String, Map<String, Object>> treeMeta, int maxSubtreeOffset) {
        var parentLinks = new HashMap<String, String>(treeMeta.size());
        treeMeta.forEach((k, row) -> parentLinks.put(k, (String) row.get("parentId")));
        try {
            return AccountingGroupRules.validateMoveAndDepth(nodeId, targetParentId, parentLinks, maxSubtreeOffset);
        } catch (AccountingGroupRules.Violation v) {
            throw new Rejection(v.status(), v.code());
        }
    }

    private record Descendant(String id, int offset) {}

    private static List<Descendant> descendants(String rootId, Map<String, Map<String, Object>> treeMeta) {
        var childrenByParent = new HashMap<String, List<String>>();
        treeMeta.forEach((id, row) -> {
            String parent = (String) row.get("parentId");
            if (parent != null) {
                childrenByParent.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(id);
            }
        });
        var result = new ArrayList<Descendant>();
        var queue = new ArrayDeque<Descendant>();
        for (String child : childrenByParent.getOrDefault(rootId, List.of())) {
            queue.add(new Descendant(child, 1));
        }
        while (!queue.isEmpty()) {
            var current = queue.poll();
            result.add(current);
            for (String child : childrenByParent.getOrDefault(current.id(), List.of())) {
                queue.add(new Descendant(child, current.offset() + 1));
            }
        }
        return result;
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

    private RowAccessControl.Predicate predicate(AccessPlan plan) {
        var compiled = access.predicate(plan, GROUP_MAPPING);
        return new RowAccessControl.Predicate(compiled.sql(), compiled.parameters(), plan);
    }

    private static RawGroup toRawGroup(Map<String, Object> row) {
        return new RawGroup(
                uuid(row.get("id")),
                uuid(row.get("parentId")),
                (int) num(row.get("depth")),
                (String) row.get("code"),
                (String) row.get("name"),
                uuid(row.get("organizationId")),
                Objects.toString(row.get("remarks"), ""),
                bool(row.get("enabled")),
                num(row.get("version")),
                bool(row.get("hasChildren")));
    }

    private static String tenant(AccessPlan plan) {
        return plan.subject().tenantId().toString();
    }

    private static byte[] verifiedTenant(AccessPlan plan) {
        UUID t = plan.subject().tenantId();
        return ByteBuffer.allocate(16).putLong(t.getMostSignificantBits()).putLong(t.getLeastSignificantBits()).array();
    }

    private static String actor(AccessPlan plan) {
        return plan.subject().accountId().toString();
    }

    private static UUID uuid(Object value) {
        return value == null ? null : UUID.fromString(value.toString());
    }

    private static long num(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static boolean bool(Object value) {
        return Boolean.TRUE.equals(value) || (value instanceof Number n && n.intValue() != 0);
    }
}
