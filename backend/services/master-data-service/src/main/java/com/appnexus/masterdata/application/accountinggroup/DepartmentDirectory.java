package com.appnexus.masterdata.application.accountinggroup;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 核算组跨上下文读取组织单元信息的输出端口；租户身份始终取自可信上下文。 */
public interface DepartmentDirectory {
    /**
     * 组织单元最小快照。
     *
     * @param id 组织 UUID
     * @param code 组织编码
     * @param name 组织名称
     * @param enabled 是否启用
     */
    record OrgInfo(UUID id, String code, String name, boolean enabled) {}

    /**
     * 校验组织属于当前租户且处于启用状态（不限制组织类型）。
     *
     * @param context 可信租户成员
     * @param organizationId 目标组织 UUID
     * @return 组织是否有效且启用
     */
    boolean isOrganizationEnabled(VerifiedTenantContext context, UUID organizationId);

    /**
     * 在调用者组织读取权限和行范围内批量查询指定组织信息；超出范围或缺少读取权限时返回受限或拒绝。
     *
     * @param context 可信租户成员
     * @param organizationIds 需要解析或核对的组织 UUID 集合
     * @return 当前主体授权范围内的组织映射
     */
    Map<UUID, OrgInfo> readableOrganizations(VerifiedTenantContext context, Collection<UUID> organizationIds);

    /**
     * 不要求组织菜单读取权，仅在已授权核算组用例内部回填所属组织或部门的显示名称。
     *
     * @param context 可信租户成员
     * @param organizationIds 组织 UUID 集合
     * @return 可查到的组织信息映射，仅含当前租户记录
     */
    Map<UUID, OrgInfo> displayOrganizations(VerifiedTenantContext context, Collection<UUID> organizationIds);

    /**
     * 查询当前租户及操作者可读范围内的全部启用组织，用于核算组表单选择所属组织。
     *
     * @param context 可信租户成员
     * @return 启用组织列表
     */
    List<com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.OrganizationOption> listEnabledOrganizations(
            VerifiedTenantContext context);
}
