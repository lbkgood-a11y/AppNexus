package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.authorization.AccessPlan;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** 项目草稿写入、采购复制到销售及父项目祖先链查询端口。 */
public interface ProjectDraftWriter {
    /**
     * 在同一数据库事务内执行草稿校验/重算并新建项目。
     *
     * @param plan create 权限范围
     * @param prepare 必须在写事务内执行的草稿校验与重算回调（供主数据/组织/字典授权读取复用事务）
     * @return 新建项目 UUID
     */
    UUID create(AccessPlan plan, Supplier<PreparedProjectRevision> prepare);

    /**
     * 在同一数据库事务内持锁、校验状态并执行草稿更新与重算。
     *
     * @param plan update 权限范围
     * @param id 项目 UUID
     * @param version 乐观锁版本
     * @param prepare 必须在写事务内执行的草稿校验与重算回调
     */
    void update(AccessPlan plan, UUID id, long version, Supplier<PreparedProjectRevision> prepare);

    /** @param plan delete 权限范围 @param id 项目 UUID @param version 乐观锁版本 */
    void delete(AccessPlan plan, UUID id, long version);

    /**
     * 将工作修订的采购明细复制到销售明细。
     *
     * @param plan update 权限范围
     * @param id 项目 UUID
     * @param version 乐观锁版本
     * @param saleCategory 目标类别 SALE110 或 SALE120，空时按采购类别自动映射
     * @param replaceExisting 是否先清空现有销售明细
     * @return 实际复制的销售明细条数
     */
    int copyPurLines(AccessPlan plan, UUID id, long version, String saleCategory, boolean replaceExisting);

    /**
     * 查询自 {@code parentId} 起向上的祖先项目 UUID 链（最多 32 层），供防环校验。
     *
     * @param tenantId 可信租户 UUID
     * @param parentId 拟设置的父项目 UUID
     * @return 祖先项目 UUID 列表（不含 null）
     */
    List<UUID> ancestorChain(UUID tenantId, UUID parentId);
}
