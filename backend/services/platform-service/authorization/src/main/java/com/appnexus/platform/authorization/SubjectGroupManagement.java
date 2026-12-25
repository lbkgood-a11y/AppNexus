package com.appnexus.platform.authorization;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 租户用户组（含部门归类组）批量授权管理公开端口；
 * 用户组将多个有效租户成员与多个租户角色绑定，启用时实时参与功能权限、行范围与字段限制计算。
 */
public interface SubjectGroupManagement {
    /**
     * 用户组摘要项。
     * @param id 用户组 UUID
     * @param code 稳定编码（同租户唯一）
     * @param name 展示名称
     * @param description 用途说明，可空
     * @param organizationId 可选关联组织 UUID，可空
     * @param enabled 是否启用
     * @param version 乐观锁版本
     * @param memberCount 当前组内有效成员数
     * @param roleCount 当前组已绑定的启用角色数
     * @param updatedAt 最后修改 UTC 时间
     */
    record Group(UUID id, String code, String name, String description, UUID organizationId,
                 boolean enabled, long version, long memberCount, long roleCount, Instant updatedAt) {}

    /** 用户组分页结果。 */
    record GroupPage(List<Group> items, long total, int page, int pageSize) {}

    /** 用户组详情快照（含成员与角色集合）。 */
    record GroupDetail(Group group, Set<UUID> memberIds, Set<UUID> roleIds) {}

    /** 新建用户组参数。 */
    record Create(String code, String name, String description, UUID organizationId) {}

    /** 更新用户组基础信息参数。 */
    record Update(String name, String description, UUID organizationId, long version) {}

    /** 分页查询当前租户用户组。 */
    GroupPage list(RoleManagement.Context context, String query, Boolean enabled, int page, int pageSize);

    /** 查询用户组详情及已绑定的成员、角色集合。 */
    GroupDetail detail(RoleManagement.Context context, UUID groupId);

    /** 在当前租户下新建用户组。 */
    Group create(RoleManagement.Context context, Create command);

    /** 更新用户组基础信息并推进版本。 */
    Group update(RoleManagement.Context context, UUID groupId, Update command);

    /** 启用或停用用户组并记录审计原因。 */
    Group setEnabled(RoleManagement.Context context, UUID groupId, long expectedVersion, boolean enabled, String reason);

    /** 删除用户组（级联清理成员与角色关联）并记录审计原因。 */
    void delete(RoleManagement.Context context, UUID groupId, long expectedVersion, String reason);

    /** 全量替换用户组成员集合并记录审计原因。 */
    GroupDetail replaceMembers(RoleManagement.Context context, UUID groupId, long expectedVersion, Set<UUID> memberIds, String reason);

    /** 全量替换用户组关联角色集合并记录审计原因。 */
    GroupDetail replaceRoles(RoleManagement.Context context, UUID groupId, long expectedVersion, Set<UUID> roleIds, String reason);
}
