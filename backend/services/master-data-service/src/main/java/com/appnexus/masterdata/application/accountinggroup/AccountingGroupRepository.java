package com.appnexus.masterdata.application.accountinggroup;

import com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.*;
import com.appnexus.platform.authorization.AccessPlan;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 核算组持久化输出端口；锁、行范围编译、写入许可与状态历史由同一事务适配器完成。 */
public interface AccountingGroupRepository {
    /** 核算组持久化原始记录。 */
    record RawGroup(UUID id, UUID parentId, int depth, String code, String name,
                    UUID organizationId, String remarks, boolean enabled, long version,
                    boolean hasChildren) {}

    /** 核算组部门关系原始记录。 */
    record RawDepartment(UUID id, UUID departmentId, boolean isDefault) {}

    /** 下游选择器分页原始记录。 */
    record SelectableRow(RawGroup group, String path, boolean leaf,
                         boolean departmentLinked, boolean departmentDefault) {}

    /** 在事务锁内校验组织范围，返回可见节点分页列表。 */
    List<RawGroup> listVisible(AccessPlan plan, String parentId, boolean rootOnly,
                               String keyword, Boolean enabled);

    /** 读取可见范围内全树用于构建路径（祖先名按当前主体可见部分拼接，断层标 parentVisible=false）。 */
    Map<UUID, RawGroup> visibleTreeIndex(AccessPlan plan);

    /** 在授权范围内读取单个节点。 */
    Optional<RawGroup> findVisible(AccessPlan plan, UUID id);

    /** 读取单个节点的全部部门关系（后续由应用层按组织读取范围过滤）。 */
    List<RawDepartment> listDepartments(AccessPlan plan, UUID id);

    /** 下游分页查询启用且可见、若传 departmentId 则已关联的核算组（默认置顶）。 */
    List<SelectableRow> querySelectable(AccessPlan readPlan, String keyword, String departmentId, int offset, int size);

    /** 统计符合 selectable 条件的总条数。 */
    long countSelectable(AccessPlan readPlan, String keyword, String departmentId);

    /** 查询某部门当前启用的默认核算组（若存在）。 */
    Optional<RawGroup> findDefaultForDepartment(AccessPlan readPlan, String departmentId);

    /** 校验指定核算组均启用、可见且（若 departmentId 非空）已关联该部门。 */
    boolean areAllSelectable(AccessPlan readPlan, Collection<String> ids, String departmentId);

    /** 在同事务内校验父节点与组织、计算深度并创建核算组。 */
    RawGroup create(AccessPlan plan, UUID parentId, String code, String name, UUID organizationId, String remarks);

    /** 在同事务内校验并发版本、移动防环与深度、同步子树深度并更新核算组。 */
    RawGroup update(AccessPlan plan, UUID id, UUID parentId, String name, UUID organizationId, String remarks, long version);

    /** 在同事务内校验启停前提、推进版本并写入启停历史。 */
    RawGroup setStatus(AccessPlan plan, UUID id, boolean enabled, long version);

    /** 在同事务内替换操作者组织范围内的适用部门并保持范围外部门不变，递增核算组版本。 */
    List<RawDepartment> assignDepartments(AccessPlan plan, UUID id, long version,
                                            Map<UUID, Boolean> visibleDesiredDepartments,
                                            Collection<UUID> protectedScopeDepartmentIds);
}
