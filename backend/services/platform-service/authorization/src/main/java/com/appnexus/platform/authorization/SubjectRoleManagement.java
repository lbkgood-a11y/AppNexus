package com.appnexus.platform.authorization;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 主体角色全量分配端口；平台账号与租户成员使用不同方法，禁止通过可选 tenantId 混用管理域。 */
public interface SubjectRoleManagement {
    /** @param roleIds 当前完整角色集合 @param authorityVersion 主体授权乐观锁版本 */
    record Assignment(Set<UUID> roleIds,long authorityVersion) {}

    /**
     * 角色已关联主体摘要；仅供授权中心列表展示，不作为运行态鉴权凭据。
     * @param id 主体标识（租户域为成员 UUID，平台域为账号 UUID）
     * @param name 主体展示名
     * @param detail 辅助账号标识（如登录用户名），可为空
     * @param enabled 主体当前是否启用
     * @param inheritDataScope 租户成员是否继承角色数据范围；平台域恒为 true
     * @param expiresAt 租户成员角色授权到期 UTC 时间，null 表示长期
     */
    record RoleSubject(UUID id, String name, String detail, boolean enabled, boolean inheritDataScope, Instant expiresAt) {}

    /**
     * 角色已关联主体分页结果。
     * @param items 当前页主体列表
     * @param total 符合筛选条件的总数
     * @param page 当前页码（从 1 开始）
     * @param pageSize 每页条数（1–100）
     */
    record RoleSubjectPage(List<RoleSubject> items, long total, int page, int pageSize) {}

    /** 查询平台账号角色；操作者必须是有效平台管理员。 */
    Assignment accountRoles(UUID actorAccountId,UUID targetAccountId);
    /** 原子覆盖平台账号角色并审计；reason 为 1–500 字符。 */
    Assignment replaceAccountRoles(UUID actorAccountId,UUID targetAccountId,long expectedVersion,Set<UUID> roleIds,String reason);
    /**
     * 分页查询指定平台角色当前关联的平台账号，避免前端全量扫描目录逐一读取主体快照。
     * @param actorAccountId 当前可信平台管理员账号 UUID
     * @param roleId 目标平台角色 UUID
     * @param query 可选关键字，按展示名或用户名模糊筛选，最长 100 字符
     * @param page 页码，从 1 开始
     * @param pageSize 每页条数，1–100
     * @return 角色关联账号分页结果
     */
    RoleSubjectPage roleAccounts(UUID actorAccountId, UUID roleId, String query, int page, int pageSize);
    /** 查询当前租户成员角色；上下文必须包含已验证操作者成员。 */
    Assignment memberRoles(RoleManagement.Context context,UUID targetMemberId);
    /** 原子覆盖当前租户成员角色并审计；角色必须全部属于当前租户。 */
    Assignment replaceMemberRoles(RoleManagement.Context context,UUID targetMemberId,long expectedVersion,Set<UUID> roleIds,String reason);
    /**
     * 分页查询当前租户内指定角色关联的有效成员及其数据范围继承摘要。
     * @param context 可信管理上下文（租户自治或平台代管）
     * @param roleId 目标租户角色 UUID
     * @param query 可选关键字，按成员展示名或用户名模糊筛选，最长 100 字符
     * @param page 页码，从 1 开始
     * @param pageSize 每页条数，1–100
     * @return 角色关联成员分页结果
     */
    RoleSubjectPage roleMembers(RoleManagement.Context context, UUID roleId, String query, int page, int pageSize);
}
