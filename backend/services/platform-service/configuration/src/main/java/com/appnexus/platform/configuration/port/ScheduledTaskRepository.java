package com.appnexus.platform.configuration.port;

import com.appnexus.platform.configuration.ScheduledTaskManagement.*;
import java.time.Instant;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** 定时任务存储端口，仅由平台持久化适配器实现。所有用户记录操作使用可信租户。 */
public interface ScheduledTaskRepository {
    /** 后台扫描只拿复合键，执行前在事务内重新读取。 */
    record Key(UUID tenantId, UUID planId) {}

    /** @return 同连接事务结果，失败时执行、尝试与计划游标共同回滚 */
    <T> T userTransaction(VerifiedTenantContext context, String permission, Supplier<T> work);

    /** @return 固定扫描操作的同连接事务结果 */
    <T> T scanTransaction(UUID tenantId, Supplier<T> work);

    /** @return 当前租户已开放且可以实际分派的目录项 */
    List<CatalogOption> catalogOptions(UUID tenantId);

    /** @return 当前计划对应目录项是否启用且仍向可信租户开放 */
    Optional<String> catalogTarget(UUID tenantId, UUID catalogId);

    /** @return 当前数据库 UTC 时间 */
    Instant now(UUID tenantId);

    /** @return 当前租户的分页计划，每页最多五十条 */
    List<Plan> plans(UUID tenantId, int offset);

    /** @return 仅含已启用租户的到期键，每批最多五十条 */
    List<Key> due(UUID scope);

    /** @return 当前租户的计划；写入用例以事务锁定计划 */
    Optional<Plan> plan(UUID tenantId, UUID planId, boolean lock);

    /** @return 尝试以跳过已加锁行的方式锁定单个待扫描计划；若已被其他实例锁定或租户不可用则返回空 */
    Optional<Plan> tryLockPlanForScan(UUID tenantId, UUID planId);

    /** @return 新建且暂停的计划 */
    Plan insert(UUID tenantId, UUID actor, Definition definition, String targetKey);

    /** @return 修改后的计划，调用者已持有计划锁 */
    Plan save(UUID tenantId, UUID actor, Plan plan);

    /** 自动触发游标独立推进，配置修订号与人工作业审计保持原值。 */
    void advance(UUID tenantId, UUID planId, Instant nextTriggerAt);

    /** @return 当前计划的执行记录，每页最多五十条 */
    List<Run> runs(UUID tenantId, UUID id, int offset);

    /** @return 相同计划、账号及请求键已完成的执行 */
    Optional<Run> manualRun(UUID tenantId, UUID planId, UUID actor, UUID requestKey);

    /**
     * 在计划锁及同一个数据库事务内完成固定的数据库检查并记录结果。
     * 持久化执行与尝试共同提交，数据库连接异常时回滚以便重试。
     * @return 已记录的执行或跳过结果
     */
    Run recordExecution(UUID tenantId, Plan plan, UUID actor, UUID requestKey, Instant scheduledAt,
                        Instant skippedFrom, String skipCode, UUID snapshotId);
}
