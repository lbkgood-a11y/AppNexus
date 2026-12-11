package com.appnexus.platform.configuration;

import com.appnexus.platform.configuration.internal.application.scheduledtask.ScheduledTaskService;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.configuration.port.ScheduledInventorySnapshot;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 租户定时任务管理及固定的进程内扫描入口。管理方法只接受安全边界提供的上下文。 */
public interface ScheduledTaskManagement {
    String SCAN_OPERATION = "ScheduledTaskPlan.scan";
    String SCAN_AUTHORITY = "system.configuration.scheduledtask:scan";
    String DATABASE_CHECK = "system.database-check";
    String INVENTORY_SNAPSHOT = "inventory.daily-snapshot";
    /**
     * 计划配置。数据库检查使用 UTC 起始时刻，库存日快照使用当地每日时间。
     * @param name 租户展示名称，去除两端空白后最多 120 字符
     * @param startsAt 数据库检查的 UTC 分钟锚点，库存日快照应为空
     * @param intervalMinutes 数据库检查固定间隔分钟数，0 为单次；库存日快照应为 0
     * @param catalogId 已向本租户开放的选项，空值沿用内置数据库检查
     * @param warehouseId 库存日快照的授权仓库 UUID
     * @param timeZone 库存日快照的 IANA 时区，数据库检查应为空
     * @param dailyTime 库存日快照的当地时间，格式 HH:mm
     */
    record Definition(String name, Instant startsAt, int intervalMinutes, UUID catalogId, UUID warehouseId, String timeZone, String dailyTime) {
        /** 原数据库检查配置继续兼容已有入口。 */
        public Definition(String name, Instant startsAt, int intervalMinutes, UUID catalogId) {
            this(name, startsAt, intervalMinutes, catalogId, null, null, null);
        }
        /** 保留原内置检查计划的调用契约。 */
        public Definition(String name, Instant startsAt, int intervalMinutes) {
            this(name, startsAt, intervalMinutes, null);
        }
    }

    /** 已开放且已接通执行器的目录选项。 */
    record CatalogOption(UUID id, String nameZh, String nameEn, String targetKey) {}

    /** @return 当前租户能用于配置计划的已启用目录项 */
    List<CatalogOption> catalogOptions(VerifiedTenantContext context);

    /** 已授权的计划及其最后修改所用的修订号。 */
    record Plan(UUID id, Definition definition, boolean enabled, long revision, Instant nextTriggerAt,
                UUID createdBy, Instant createdAt, UUID updatedBy, Instant updatedAt, String targetKey, UUID runAccountId) {}

    /** 计划的执行历史摘要，系统自动执行可无发起人。 */
    record Run(UUID id, long planRevision, String triggerSource, Instant scheduledAt, String status,
               Instant startedAt, Instant finishedAt, String failureCode, UUID snapshotId,
               UUID createdBy, Instant createdAt, UUID updatedBy, Instant updatedAt) {}

    /** 用例拒绝，供入口转换为统一异常。 */
    enum Rejection { INVALID, MISSING, CONFLICT }

    /** 有效租户范围内的计划校验错误。 */
    final class Rejected extends RuntimeException {
        private final Rejection reason;

        /** @param reason 固定的校验拒绝类型 */
        public Rejected(Rejection reason) {
            this.reason = reason;
        }

        /** @return 固定拒绝类型 */
        public Rejection reason() {
            return reason;
        }
    }

    /** @return 当前租户的计划，按创建时间倒序 */
    List<Plan> plans(VerifiedTenantContext context, int offset);

    /** @return 新计划，默认暂停 */
    Plan create(VerifiedTenantContext context, Definition definition);

    /** @return 新配置及修订号；失效的修订号将被拒绝 */
    Plan update(VerifiedTenantContext context, UUID id, long revision, Definition definition);

    /** @return 更新后的启停状态；启用时从数据库当前时间重新计算 */
    Plan enable(VerifiedTenantContext context, UUID id, long revision, boolean enabled);

    /** @return 下一批最多五个触发时刻，基于数据库时钟 */
    List<Instant> preview(VerifiedTenantContext context, Definition definition);

    /** @return 本次执行；相同请求 UUID 返回原执行记录 */
    Run run(VerifiedTenantContext context, UUID id, UUID requestKey);

    /** @return 指定计划最近的执行记录，包括手动和自动触发 */
    List<Run> runs(VerifiedTenantContext context, UUID id, int offset);

    /** 固定进程内扫描。单次扫描最多处理一批计划，无 HTTP 映射。 */
    void scan();

    /** @return 由组合根装配的定时任务用例 */
    static ScheduledTaskManagement create(ScheduledTaskRepository repository, ScheduledInventorySnapshot snapshots) {
        return new ScheduledTaskService(repository, snapshots);
    }
}
