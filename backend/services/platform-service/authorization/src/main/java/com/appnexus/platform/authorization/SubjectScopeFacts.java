package com.appnexus.platform.authorization;

import java.util.Set;
import java.util.UUID;

/**
 * 运行态主体业务归属事实公开端口；由领域模块（组织/人员与主数据）提供可信组织与仓库集合，
 * 供行权限执行器在当次请求内解析 ORGANIZATION 主体与 CURRENT_ORGANIZATION / CURRENT_ORGANIZATION_SUBTREE / CURRENT_WAREHOUSE 动态参数。
 * 缺省或上下文不足时返回空集合（Fail-Closed），不跨模块直查业务表。
 */
public interface SubjectScopeFacts {
    /**
     * 读取指定租户成员当前有效任职的启用组织 UUID 集合。
     * @param tenantId 可信租户 UUID
     * @param memberId 可信租户成员 UUID
     * @return 不可变组织 UUID 集合；无有效任职时返回空集合
     */
    Set<UUID> memberOrganizations(UUID tenantId, UUID memberId);

    /**
     * 读取指定租户内归属于给定组织集合的启用仓库 UUID 集合。
     * @param tenantId 可信租户 UUID
     * @param organizationIds 已解析的组织 UUID 集合（含子树展开结果）
     * @return 不可变仓库 UUID 集合；无归属启用仓库时返回空集合
     */
    Set<UUID> organizationWarehouses(UUID tenantId, Set<UUID> organizationIds);
}
