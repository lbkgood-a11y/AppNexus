package com.appnexus.platform.persistence.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.ScheduledTaskManagement.*;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 同库定时任务存储。每个固定 Mapper 调用均验证同一事务中签发的统一许可。 */
@Repository
public class MyBatisScheduledTaskRepository implements ScheduledTaskRepository {
    private static final String KEY = ScheduledTaskMapper.KEY;
    private final ScheduledTaskMapper mapper;
    private final AccessAuthorization authorization;
    private final ScopedWriteGate gate;
    private final ScheduledOperations scheduled;
    private final TransactionTemplate transaction;

    /** @param manager 与平台调度及授权存储共用的数据源事务管理器 */
    public MyBatisScheduledTaskRepository(ScheduledTaskMapper mapper, AccessAuthorization authorization,
                                        ScopedWriteGate gate, ScheduledOperations scheduled,
                                        PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.authorization = authorization;
        this.gate = gate;
        this.scheduled = scheduled;
        this.transaction = new TransactionTemplate(manager);
    }

    @Override
    public <T> T userTransaction(VerifiedTenantContext context, String permission, Supplier<T> work) {
        var subject = AccessAuthorization.Subject.tenant(context.accountId(), context.tenantId(), context.memberId());
        return transaction.execute(status -> {
            gate.authorizeServiceOperation(context.tenantId(), ScheduledTaskMapper.PERMISSION, List.of(KEY),
                () -> authorization.hasPermission(subject, permission));
            return work.get();
        });
    }

    @Override
    public <T> T scanTransaction(UUID tenantId, Supplier<T> work) {
        return transaction.execute(status -> {
            scheduled.require(ScheduledTaskManagement.SCAN_OPERATION, ScheduledTaskManagement.SCAN_AUTHORITY);
            gate.authorizeServiceOperation(tenantId, ScheduledTaskMapper.PERMISSION, List.of(KEY), () -> true);
            return work.get();
        });
    }

    @Override
    public List<CatalogOption> catalogOptions(UUID tenantId) {
        return mapper.catalogOptions(tenantId.toString(), KEY).stream()
            .map(row -> new CatalogOption(uuid(row.id()), row.nameZh(), row.nameEn(), row.targetKey())).toList();
    }

    @Override
    public Optional<String> catalogTarget(UUID tenantId, UUID catalogId) {
        return Optional.ofNullable(mapper.lockCatalog(tenantId.toString(), KEY, catalogId.toString()));
    }

    @Override
    public Instant now(UUID tenantId) {
        var time = mapper.now(tenantId.toString(), KEY);
        if (time == null) throw new Rejected(Rejection.MISSING);
        return time;
    }

    @Override
    public List<Plan> plans(UUID tenantId, int offset) {
        return mapper.plans(tenantId.toString(), KEY, offset).stream().map(MyBatisScheduledTaskRepository::plan).toList();
    }

    @Override
    public List<Key> due(UUID scope) {
        return mapper.due(scope.toString(), KEY).stream().map(row -> new Key(uuid(row.tenant()), uuid(row.id()))).toList();
    }

    @Override
    public Optional<Plan> plan(UUID tenantId, UUID planId, boolean lock) {
        var tenant = tenantId.toString();
        var id = planId.toString();
        if (lock && mapper.lockTenant(tenant, KEY) == null) return Optional.empty();
        return Optional.ofNullable(lock ? mapper.lockPlan(tenant, KEY, id) : mapper.plan(tenant, KEY, id))
            .map(MyBatisScheduledTaskRepository::plan);
    }

    @Override
    public Optional<Plan> tryLockPlanForScan(UUID tenantId, UUID planId) {
        var tenant = tenantId.toString();
        if (mapper.shareTenant(tenant, KEY) == null) return Optional.empty();
        return Optional.ofNullable(mapper.tryLockPlanForScan(tenant, KEY, planId.toString()))
            .map(MyBatisScheduledTaskRepository::plan);
    }

    @Override
    public Plan insert(UUID tenantId, UUID actor, Definition definition, String targetKey) {
        var tenant = tenantId.toString();
        if (mapper.lockTenant(tenant, KEY) == null) throw new Rejected(Rejection.MISSING);
        var id = UUID.randomUUID();
        requireOne(mapper.insert(tenant, KEY, id.toString(), actor.toString(), definition.name(),
            definition.startsAt(), interval(definition), catalogKey(definition), targetKey,
            text(definition.warehouseId()), definition.timeZone(), definition.dailyTime()));
        return plan(tenantId, id, false).orElseThrow();
    }

    @Override
    public Plan save(UUID tenantId, UUID actor, Plan plan) {
        requireOne(mapper.save(tenantId.toString(), KEY, plan.id().toString(), actor.toString(), plan, interval(plan.definition()), catalogKey(plan.definition()), text(plan.definition().warehouseId()), text(plan.runAccountId())));
        return plan(tenantId, plan.id(), false).orElseThrow();
    }

    @Override
    public void advance(UUID tenantId, UUID planId, Instant nextTriggerAt) {
        requireOne(mapper.advance(tenantId.toString(), KEY, planId.toString(), nextTriggerAt));
    }

    @Override
    public List<Run> runs(UUID tenantId, UUID id, int offset) {
        return mapper.runs(tenantId.toString(), KEY, id.toString(), offset).stream()
            .map(MyBatisScheduledTaskRepository::run).toList();
    }

    @Override
    public Optional<Run> manualRun(UUID tenantId, UUID planId, UUID actor, UUID requestKey) {
        return Optional.ofNullable(mapper.manualRun(tenantId.toString(), KEY, planId.toString(), actor.toString(),
            requestKey.toString())).map(MyBatisScheduledTaskRepository::run);
    }

    @Override
    public Run recordExecution(UUID tenantId, Plan plan, UUID actor, UUID requestKey, Instant scheduledAt,
                               Instant skippedFrom, String skipCode, UUID snapshotId) {
        var tenant = tenantId.toString();
        var execution = UUID.randomUUID().toString();
        var account = actor == null ? null : actor.toString();
        var request = requestKey == null ? null : requestKey.toString();
        // 固定目标核对连接及当前租户的活动状态。连接错误时执行、尝试和游标一并回滚。
        var checkedAt = skipCode == null ? now(tenantId) : null;
        var row = new ScheduledTaskMapper.ExecutionPo(execution, plan.id().toString(), plan.revision(),
            actor == null ? "SCHEDULE" : "MANUAL", scheduledAt, skippedFrom, account, request,
            plan.definition().startsAt() == null ? null : plan.definition().startsAt().toString(), plan.definition().intervalMinutes(),
            skipCode == null ? "SUCCEEDED" : "SKIPPED", checkedAt, skipCode, plan.targetKey(), text(snapshotId),
            text(plan.definition().warehouseId()), plan.definition().timeZone(), plan.definition().dailyTime());
        requireOne(mapper.insertRun(tenant, KEY, row));
        if (checkedAt != null) requireOne(mapper.attempt(tenant, KEY, UUID.randomUUID().toString(), execution, checkedAt, account));
        return run(mapper.run(tenant, KEY, execution));
    }

    private static Plan plan(ScheduledTaskMapper.PlanPo row) {
        return new Plan(uuid(row.id()), new Definition(row.name(), row.startsAt(), row.minutes(), uuid(row.catalogId()), uuid(row.warehouseId()),
            row.dailyTime() == null ? null : row.timeZone(), row.dailyTime()), row.enabled(),
            row.revision(), row.nextTriggerAt(), uuid(row.createdBy()), row.createdAt(), uuid(row.updatedBy()), row.updatedAt(),
            row.targetKey(), uuid(row.runAccountId()));
    }

    private static Run run(ScheduledTaskMapper.RunPo row) {
        return new Run(uuid(row.id()), row.planRevision(), row.triggerSource(), row.scheduledAt(), row.status(), row.startedAt(),
            row.finishedAt(), row.failureCode(), uuid(row.snapshotId()), uuid(row.createdBy()), row.createdAt(), uuid(row.updatedBy()), row.updatedAt());
    }

    private static UUID uuid(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static String text(UUID value) {
        return value == null ? null : value.toString();
    }

    private static String catalogKey(Definition definition) {
        return definition.catalogId() == null ? null : definition.catalogId().toString();
    }

    private static Integer interval(Definition definition) {
        return definition.intervalMinutes() == 0 ? null : definition.intervalMinutes();
    }

    private static void requireOne(int count) {
        if (count != 1) throw new Rejected(Rejection.CONFLICT);
    }
}
