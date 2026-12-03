package com.appnexus.platform.configuration;

import com.appnexus.platform.configuration.internal.application.scheduledtask.ScheduledTaskService;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 租户定时任务管理及固定的进程内扫描入口。管理方法只接受安全边界提供的上下文。 */
public interface ScheduledTaskManagement {
    String SCAN_OPERATION = "ScheduledTaskPlan.scan";
    String SCAN_AUTHORITY = "system.configuration.scheduledtask:scan";
    /** 计划配置。起始时间为 UTC 分钟，间隔分钟数为零时只运行一次。 */
    record Definition(String name, Instant startsAt, int intervalMinutes) {}

    /** 已授权的计划及其最后修改所用的修订号。 */
    record Plan(UUID id, Definition definition, boolean enabled, long revision, Instant nextTriggerAt,
                UUID createdBy, Instant createdAt, UUID updatedBy, Instant updatedAt) {}

    /** 计划的执行历史摘要，系统自动执行可无发起人。 */
    record Run(UUID id, String triggerSource, Instant scheduledAt, String status,
               Instant startedAt, Instant finishedAt, String failureCode,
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
    static ScheduledTaskManagement create(ScheduledTaskRepository repository) {
        return new ScheduledTaskService(repository);
    }
}
