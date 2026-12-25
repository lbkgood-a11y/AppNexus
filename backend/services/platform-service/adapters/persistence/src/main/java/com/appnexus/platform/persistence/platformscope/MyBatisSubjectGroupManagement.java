package com.appnexus.platform.persistence.platformscope;

import com.appnexus.platform.authorization.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 租户用户组批量授权用例实现；严格校验租户管理权、成员/角色/组织同租户有效性、乐观锁版本及同事务审计。
 */
@Service
public class MyBatisSubjectGroupManagement implements SubjectGroupManagement, DataAccessDeclaration.Executor {
    /** @return 由当前受控用例按租户隔离执行的用户组资源标识 */
    @Override
    public Set<String> enforcedResources() {
        return Set.of("access.tenant.group");
    }
    private final SubjectGroupMapper groups;
    private final SubjectRoleMapper subjects;
    private final RolePermissionMapper rolePermissions;
    private final ScopedWriteGate sqlGate;
    private final AuthorityEvents events;

    public MyBatisSubjectGroupManagement(SubjectGroupMapper groups, SubjectRoleMapper subjects,
                                         RolePermissionMapper rolePermissions, ScopedWriteGate sqlGate,
                                         AuthorityEvents events) {
        this.groups = groups;
        this.subjects = subjects;
        this.rolePermissions = rolePermissions;
        this.sqlGate = sqlGate;
        this.events = events;
    }

    @Override
    @Transactional(readOnly = true)
    public GroupPage list(RoleManagement.Context context, String query, Boolean enabled, int page, int pageSize) {
        var ctx = tenant(context);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        String tenantId = ctx.tenantId().toString();
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(tenantId), () -> true);
        String pattern = likePattern(query);
        long total = groups.count(tenantId, pattern, enabled);
        int offset = Math.toIntExact((long) (safePage - 1) * safeSize);
        var items = total == 0 ? List.<Group>of()
                : groups.list(tenantId, pattern, enabled, offset, safeSize).stream().map(this::mapGroup).toList();
        return new GroupPage(items, total, safePage, safeSize);
    }

    @Override
    @Transactional(readOnly = true)
    public GroupDetail detail(RoleManagement.Context context, UUID groupId) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        var row = groups.findById(tenantId, id);
        if (row == null) throw notFound();
        return new GroupDetail(
                mapGroup(row),
                groups.memberIds(tenantId, id).stream().map(UUID::fromString).collect(Collectors.toUnmodifiableSet()),
                groups.roleIds(tenantId, id).stream().map(UUID::fromString).collect(Collectors.toUnmodifiableSet())
        );
    }

    @Override
    @Transactional
    public Group create(RoleManagement.Context context, Create command) {
        var ctx = tenant(context);
        Objects.requireNonNull(command);
        String code = validCode(command.code());
        String name = validName(command.name());
        String description = validDescription(command.description());
        UUID groupId = UUID.randomUUID();
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        validateOrganization(ctx.tenantId(), command.organizationId());
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        groups.insertGroup(tenantId, id, code, name, description, text(command.organizationId()), ctx.actorAccountId().toString());
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(), "SUBJECT_GROUP_CREATED",
                "创建用户组：" + code, "{}", "{\"code\":\"" + code + "\"}");
        return mapGroup(groups.findById(tenantId, id));
    }

    @Override
    @Transactional
    public Group update(RoleManagement.Context context, UUID groupId, Update command) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        Objects.requireNonNull(command);
        String name = validName(command.name());
        String description = validDescription(command.description());
        validVersion(command.version());
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        validateOrganization(ctx.tenantId(), command.organizationId());
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        var locked = groups.lockById(tenantId, id);
        if (locked == null) throw notFound();
        if (((Number) locked.get("version")).longValue() != command.version()) throw conflict();
        if (groups.updateGroup(tenantId, id, name, description, text(command.organizationId()), command.version(), ctx.actorAccountId().toString()) != 1) {
            throw conflict();
        }
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(), "SUBJECT_GROUP_UPDATED",
                "更新用户组信息", "{\"name\":\"" + escapeJson(String.valueOf(locked.get("name"))) + "\"}",
                "{\"name\":\"" + escapeJson(name) + "\"}");
        return mapGroup(groups.findById(tenantId, id));
    }

    @Override
    @Transactional
    public Group setEnabled(RoleManagement.Context context, UUID groupId, long expectedVersion, boolean enabled, String reason) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        validVersion(expectedVersion);
        requiredReason(reason);
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        var locked = groups.lockById(tenantId, id);
        if (locked == null) throw notFound();
        if (((Number) locked.get("version")).longValue() != expectedVersion) throw conflict();
        if (groups.updateEnabled(tenantId, id, enabled, expectedVersion, ctx.actorAccountId().toString()) != 1) throw conflict();
        events.invalidated(ctx.tenantId(), groupId);
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(),
                enabled ? "SUBJECT_GROUP_ENABLED" : "SUBJECT_GROUP_DISABLED",
                reason.trim(), "{\"enabled\":" + flag(locked.get("enabled")) + "}", "{\"enabled\":" + enabled + "}");
        return mapGroup(groups.findById(tenantId, id));
    }

    @Override
    @Transactional
    public void delete(RoleManagement.Context context, UUID groupId, long expectedVersion, String reason) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        validVersion(expectedVersion);
        requiredReason(reason);
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        var locked = groups.lockById(tenantId, id);
        if (locked == null) throw notFound();
        if (((Number) locked.get("version")).longValue() != expectedVersion) throw conflict();
        if (groups.deleteGroup(tenantId, id, expectedVersion) != 1) throw conflict();
        events.invalidated(ctx.tenantId(), groupId);
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(), "SUBJECT_GROUP_DELETED",
                reason.trim(), "{\"code\":\"" + escapeJson(String.valueOf(locked.get("code"))) + "\"}", "{}");
    }

    @Override
    @Transactional
    public GroupDetail replaceMembers(RoleManagement.Context context, UUID groupId, long expectedVersion, Set<UUID> memberIds, String reason) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        Objects.requireNonNull(memberIds);
        validVersion(expectedVersion);
        requiredReason(reason);
        if (memberIds.size() > 500 || memberIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("单用户组成员数量上限为 500 且不能为空");
        }
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        var locked = groups.lockById(tenantId, id);
        if (locked == null) throw notFound();
        if (((Number) locked.get("version")).longValue() != expectedVersion) throw conflict();
        var sorted = memberIds.stream().map(UUID::toString).sorted().toList();
        if (!sorted.isEmpty() && rolePermissions.validMembers(tenantId, sorted) != sorted.size()) {
            throw new RoleManagementException("SUBJECT_NOT_FOUND", "存在无效或不属于当前租户的成员");
        }
        var before = groups.memberIds(tenantId, id);
        groups.clearMembers(tenantId, id);
        if (!sorted.isEmpty()) groups.insertMembers(tenantId, id, sorted, ctx.actorAccountId().toString());
        if (groups.bumpVersion(tenantId, id, expectedVersion, ctx.actorAccountId().toString()) != 1) throw conflict();
        events.invalidated(ctx.tenantId(), groupId);
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(), "SUBJECT_GROUP_MEMBERS_REPLACED",
                reason.trim(), jsonArray(before), jsonArray(sorted));
        return detail(ctx, groupId);
    }

    @Override
    @Transactional
    public GroupDetail replaceRoles(RoleManagement.Context context, UUID groupId, long expectedVersion, Set<UUID> roleIds, String reason) {
        var ctx = tenant(context);
        Objects.requireNonNull(groupId);
        Objects.requireNonNull(roleIds);
        validVersion(expectedVersion);
        requiredReason(reason);
        if (roleIds.size() > 100 || roleIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("单用户组关联角色数量上限为 100 且不能为空");
        }
        String tenantId = ctx.tenantId().toString(), id = groupId.toString();
        sqlGate.authorizeServiceOperation(ctx.tenantId(), "access.group:write", List.of(id), () -> true);
        sqlGate.authorizeServiceRead(ctx.tenantId(), "access.group:read", List.of(id), () -> true);
        var locked = groups.lockById(tenantId, id);
        if (locked == null) throw notFound();
        if (((Number) locked.get("version")).longValue() != expectedVersion) throw conflict();
        var sorted = roleIds.stream().map(UUID::toString).sorted().toList();
        if (!sorted.isEmpty() && subjects.lockRoles("TENANT", tenantId, sorted).size() != sorted.size()) {
            throw new RoleManagementException("ROLE_SCOPE_MISMATCH", "角色不存在、已停用或不属于当前租户");
        }
        var before = groups.roleIds(tenantId, id);
        groups.clearRoles(tenantId, id);
        if (!sorted.isEmpty()) groups.insertRoles(tenantId, id, sorted, ctx.actorAccountId().toString());
        if (groups.bumpVersion(tenantId, id, expectedVersion, ctx.actorAccountId().toString()) != 1) throw conflict();
        events.invalidated(ctx.tenantId(), groupId);
        groups.insertAudit(tenantId, id, ctx.actorAccountId().toString(), "SUBJECT_GROUP_ROLES_REPLACED",
                reason.trim(), jsonArray(before), jsonArray(sorted));
        return detail(ctx, groupId);
    }

    private void validateOrganization(UUID tenantId, UUID organizationId) {
        if (organizationId == null) return;
        sqlGate.authorizeServiceRead(tenantId, "access.role:validate_organizations", List.of(tenantId.toString()), () -> true);
        if (rolePermissions.validOrganizations(tenantId.toString(), List.of(organizationId.toString())) != 1) {
            throw new IllegalArgumentException("关联组织不存在或不属于当前租户");
        }
    }

    private RoleManagement.Context tenant(RoleManagement.Context c) {
        Objects.requireNonNull(c);
        Objects.requireNonNull(c.actorAccountId());
        Objects.requireNonNull(c.tenantId());
        if (c.actorMemberId() == null) {
            if (!subjects.platformAdministrator(c.actorAccountId().toString())) {
                throw new SecurityException("Subject group authority required");
            }
            return c;
        }
        if (!subjects.tenantAdministrator(c.actorAccountId().toString(), c.tenantId().toString(), c.actorMemberId().toString())) {
            throw new SecurityException("Subject group authority required");
        }
        return c;
    }

    private Group mapGroup(Map<String, Object> row) {
        return new Group(
                UUID.fromString((String) row.get("id")),
                (String) row.get("code"),
                (String) row.get("name"),
                (String) row.get("description"),
                row.get("organization_id") == null ? null : UUID.fromString((String) row.get("organization_id")),
                flag(row.get("enabled")),
                ((Number) row.get("version")).longValue(),
                row.get("member_count") instanceof Number n ? n.longValue() : 0L,
                row.get("role_count") instanceof Number n ? n.longValue() : 0L,
                instant(row.get("updated_at"))
        );
    }

    private static String validCode(String code) {
        if (code == null || !code.trim().matches("[A-Za-z0-9][A-Za-z0-9._-]{1,63}")) {
            throw new IllegalArgumentException("用户组编码须为 2–64 位字母数字及 ._-");
        }
        return code.trim();
    }

    private static String validName(String name) {
        if (name == null || name.isBlank() || name.trim().length() > 128) {
            throw new IllegalArgumentException("用户组名称须为 1–128 字符");
        }
        return name.trim();
    }

    private static String validDescription(String description) {
        if (description == null || description.isBlank()) return null;
        if (description.trim().length() > 500) throw new IllegalArgumentException("说明不能超过 500 字符");
        return description.trim();
    }

    private static void validVersion(long v) {
        if (v < 1) throw new IllegalArgumentException("版本号无效");
    }

    private static void requiredReason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw new IllegalArgumentException("原因须为 1–500 字符");
        }
    }

    private static String likePattern(String query) {
        if (query == null || query.isBlank()) return null;
        String trimmed = query.trim();
        if (trimmed.length() > 100) throw new IllegalArgumentException("检索关键字不能超过 100 字符");
        return "%" + trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static String text(UUID id) { return id == null ? null : id.toString(); }
    private static boolean flag(Object v) { return Boolean.TRUE.equals(v) || (v instanceof Number n && n.intValue() != 0); }
    private static Instant instant(Object v) {
        if (v == null) return null;
        if (v instanceof Instant i) return i;
        if (v instanceof java.sql.Timestamp ts) return ts.toInstant();
        if (v instanceof java.time.LocalDateTime ldt) return ldt.toInstant(java.time.ZoneOffset.UTC);
        return Instant.parse(v.toString());
    }
    private static String jsonArray(Collection<String> ids) {
        return ids.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(",", "[", "]"));
    }
    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
    private static RoleManagementException notFound() {
        return new RoleManagementException("SUBJECT_GROUP_NOT_FOUND", "用户组不存在或不属于当前租户");
    }
    private static RoleManagementException conflict() {
        return new RoleManagementException("SUBJECT_GROUP_VERSION_CONFLICT", "用户组已被其他管理员修改，请刷新后重试");
    }
}
