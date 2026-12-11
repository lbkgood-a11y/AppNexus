package com.appnexus.platform.configuration.internal.application.scheduledtask;

import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.internal.domain.scheduledtask.AnchoredTriggerRule;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.configuration.port.ScheduledInventorySnapshot;
import com.appnexus.platform.configuration.internal.domain.scheduledtask.DailyTriggerRule;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.error.ProtocolRejection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 协调调度、游标和执行记录。自动和立即执行通过同一计划锁串行。 */
public final class ScheduledTaskService implements ScheduledTaskManagement {
    private static final System.Logger LOG = System.getLogger(ScheduledTaskService.class.getName());
    private static final UUID SCAN_SCOPE = new UUID(0, 0);
    private static final String READ = "configuration.scheduledtask:read";
    private static final String MANAGE = "configuration.scheduledtask:manage";
    private static final String RUN = "configuration.scheduledtask:run";
    private static final Instant MIN_START = Instant.parse("1970-01-01T00:01:00Z");
    private static final Instant MAX_START = Instant.parse("2038-01-19T03:14:00Z");
    private final ScheduledTaskRepository repository;
    private final ScheduledInventorySnapshot snapshots;

    /** @param repository 固定存储与可信同连接事务端口 */
    public ScheduledTaskService(ScheduledTaskRepository repository, ScheduledInventorySnapshot snapshots) {
        this.repository = repository;
        this.snapshots = snapshots;
    }

    @Override
    public List<CatalogOption> catalogOptions(VerifiedTenantContext context) {
        return repository.userTransaction(context, MANAGE, () -> repository.catalogOptions(context.tenantId()));
    }

    @Override
    public List<Plan> plans(VerifiedTenantContext context, int offset) {
        return repository.userTransaction(context, READ, () -> repository.plans(context.tenantId(), pageOffset(offset)));
    }

    @Override
    public Plan create(VerifiedTenantContext context, Definition definition) {
        return repository.userTransaction(context, MANAGE, () -> {
            var configured = configure(context, definition);
            return repository.insert(context.tenantId(), context.accountId(), configured.definition(), configured.target());
        });
    }

    @Override
    public Plan update(VerifiedTenantContext context, UUID id, long revision, Definition definition) {
        return repository.userTransaction(context, MANAGE, () -> {
            var current = locked(context.tenantId(), id, revision);
            var configured = configure(context, definition);
            return save(context, current, configured.definition(), current.enabled(), configured.target(), context.accountId());
        });
    }

    @Override
    public Plan enable(VerifiedTenantContext context, UUID id, long revision, boolean enabled) {
        return repository.userTransaction(context, MANAGE, () -> {
            var current = locked(context.tenantId(), id, revision);
            if (enabled) {
                if (!isCatalogAvailable(context.tenantId(), current)) throw new Rejected(Rejection.MISSING);
                if (INVENTORY_SNAPSHOT.equals(current.targetKey())) {
                    snapshots.validate(context, current.definition().warehouseId());
                    if (!context.accountId().equals(current.runAccountId())) throw new Rejected(Rejection.INVALID);
                }
            }
            return current.enabled() == enabled ? current : save(context, current, current.definition(), enabled,
                current.targetKey(), current.runAccountId());
        });
    }

    @Override
    public List<Instant> preview(VerifiedTenantContext context, Definition definition) {
        return repository.userTransaction(context, MANAGE, () -> {
            var valid = configure(context, definition).definition();
            var times = new ArrayList<Instant>();
            var next = next(valid, repository.now(context.tenantId()));
            while (next.isPresent() && times.size() < 5 && !next.get().isAfter(MAX_START)) {
                times.add(next.get());
                next = next(valid, next.get());
            }
            return List.copyOf(times);
        });
    }

    @Override
    public Run run(VerifiedTenantContext context, UUID id, UUID requestKey) {
        if (requestKey == null) throw new Rejected(Rejection.INVALID);
        return repository.userTransaction(context, RUN, () -> {
            var plan = repository.plan(context.tenantId(), id, true).orElseThrow(() -> new Rejected(Rejection.MISSING));
            if (!isCatalogAvailable(context.tenantId(), plan)) throw new Rejected(Rejection.MISSING);
            var previous = repository.manualRun(context.tenantId(), id, context.accountId(), requestKey);
            if (previous.isEmpty()) return execute(context.tenantId(), plan, context, requestKey, null);
            var run = previous.get();
            if (run.planRevision() != plan.revision()) throw new Rejected(Rejection.CONFLICT);
            if (INVENTORY_SNAPSHOT.equals(plan.targetKey())) snapshots.validate(context, plan.definition().warehouseId());
            return run;
        });
    }

    @Override
    public List<Run> runs(VerifiedTenantContext context, UUID id, int offset) {
        return repository.userTransaction(context, READ, () -> {
            repository.plan(context.tenantId(), id, false).orElseThrow(() -> new Rejected(Rejection.MISSING));
            return repository.runs(context.tenantId(), id, pageOffset(offset));
        });
    }

    @Override
    public void scan() {
        var keys = repository.scanTransaction(SCAN_SCOPE, () -> repository.due(SCAN_SCOPE));
        for (var key : keys) {
            try {
                scanPlan(key);
            } catch (TargetDenied denied) {
                try {
                    // 目标事务已回滚。只对同一修订及尚未被消费的计划时刻记账。
                    repository.scanTransaction(key.tenantId(), () -> {
                        var current = repository.tryLockPlanForScan(key.tenantId(), key.planId()).orElse(null);
                        if (current != null && current.enabled() && current.revision() == denied.revision
                                && denied.cursor.equals(current.nextTriggerAt())) {
                            recordMissedBefore(key.tenantId(), current, denied.tick);
                            repository.recordExecution(key.tenantId(), current, null, null, denied.tick,
                                denied.tick, "TARGET_ACCESS_DENIED", null);
                            repository.advance(key.tenantId(), key.planId(), nextTrigger(current.definition(), denied.tick));
                        }
                        return null;
                    });
                } catch (RuntimeException recordingFailure) {
                    LOG.log(System.Logger.Level.WARNING,
                        "Scheduled plan denial record failed planId={0} tenantId={1} type={2}",
                        key.planId(), key.tenantId(), recordingFailure.getClass().getSimpleName());
                }
            } catch (RuntimeException failure) {
                // 单条计划异常不得阻塞同批其余租户的到期计划，且日志只记录标识和异常类型。
                LOG.log(System.Logger.Level.WARNING,
                    "Scheduled plan scan failed planId={0} tenantId={1} type={2}",
                    key.planId(), key.tenantId(), failure.getClass().getSimpleName());
            }
        }
    }

    private void scanPlan(ScheduledTaskRepository.Key key) {
        repository.scanTransaction(key.tenantId(), () -> {
            var plan = repository.tryLockPlanForScan(key.tenantId(), key.planId()).orElse(null);
            if (plan == null || !plan.enabled() || plan.nextTriggerAt() == null) return null;
            var now = repository.now(key.tenantId());
            var skippedFrom = plan.nextTriggerAt();
            if (skippedFrom.isAfter(now)) return null;
            var definition = plan.definition();
            var latest = latest(definition, now);

            // 首版默认不补跑。60 秒内的最近到期时刻容纳正常扫描抖动，历史时段合并留痕。
            if (!isCatalogAvailable(key.tenantId(), plan)) {
                repository.recordExecution(key.tenantId(), plan, null, null, latest, skippedFrom, "CATALOG_UNAVAILABLE", null);
            } else if (!latest.isAfter(now.minusSeconds(60))) {
                repository.recordExecution(key.tenantId(), plan, null, null, latest, skippedFrom, "MISSED_WINDOW", null);
            } else {
                recordMissedBefore(key.tenantId(), plan, latest);
                execute(key.tenantId(), plan, null, null, latest);
            }
            repository.advance(key.tenantId(), key.planId(), nextTrigger(definition, now));
            return null;
        });
    }

    /** 只合并实际尝试时刻之前的漏跑，避免把本次尝试的结果归给历史时段。 */
    private void recordMissedBefore(UUID tenantId, Plan plan, Instant tick) {
        var cursor = plan.nextTriggerAt();
        if (cursor.isBefore(tick)) {
            var previous = latest(plan.definition(), tick.minusNanos(1));
            repository.recordExecution(tenantId, plan, null, null, previous, cursor, "MISSED_WINDOW", null);
        }
    }

    private Plan locked(UUID tenantId, UUID id, long revision) {
        var current = repository.plan(tenantId, id, true).orElseThrow(() -> new Rejected(Rejection.MISSING));
        if (current.revision() != revision) throw new Rejected(Rejection.CONFLICT);
        return current;
    }

    private Plan save(VerifiedTenantContext context, Plan current, Definition definition, boolean enabled,
                      String target, UUID delegate) {
        var next = enabled ? nextTrigger(definition, repository.now(context.tenantId())) : null;
        if (enabled && next == null) throw new Rejected(Rejection.INVALID);
        return repository.save(context.tenantId(), context.accountId(), new Plan(current.id(), definition,
            enabled, current.revision() + 1, next, null, null, null, null, target, delegate));
    }

    private record Configured(Definition definition, String target) {}

    private Configured configure(VerifiedTenantContext context, Definition input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 120) {
            throw new Rejected(Rejection.INVALID);
        }
        var target = input.catalogId() == null ? DATABASE_CHECK
            : repository.catalogTarget(context.tenantId(), input.catalogId()).orElseThrow(() -> new Rejected(Rejection.MISSING));
        if (INVENTORY_SNAPSHOT.equals(target)) {
            if (input.warehouseId() == null || input.timeZone() == null || input.dailyTime() == null
                    || !input.dailyTime().matches("([01][0-9]|2[0-3]):[0-5][0-9]")
                    || !ZoneId.getAvailableZoneIds().contains(input.timeZone())
                    || input.timeZone().length() > 64 || input.startsAt() != null || input.intervalMinutes() != 0) {
                throw new Rejected(Rejection.INVALID);
            }
            snapshots.validate(context, input.warehouseId());
            return new Configured(new Definition(input.name().strip(), null, 0, input.catalogId(),
                input.warehouseId(), input.timeZone(), input.dailyTime()), target);
        }
        if (!DATABASE_CHECK.equals(target) || input.startsAt() == null || input.startsAt().isBefore(MIN_START)
                || input.startsAt().isAfter(MAX_START) || input.intervalMinutes() < 0 || input.intervalMinutes() > 525600
                || input.warehouseId() != null || input.dailyTime() != null || input.timeZone() != null) {
            throw new Rejected(Rejection.INVALID);
        }
        try {
            rule(input);
        } catch (IllegalArgumentException invalid) {
            throw new Rejected(Rejection.INVALID);
        }
        return new Configured(new Definition(input.name().strip(), input.startsAt(), input.intervalMinutes(), input.catalogId()), target);
    }

    private boolean isCatalogAvailable(UUID tenantId, Plan plan) {
        var id = plan.definition().catalogId();
        return id == null ? DATABASE_CHECK.equals(plan.targetKey())
            : repository.catalogTarget(tenantId, id).filter(plan.targetKey()::equals).isPresent();
    }

    private Run execute(UUID tenantId, Plan plan, VerifiedTenantContext manual, UUID requestKey, Instant scheduledAt) {
        UUID snapshotId = null;
        if (INVENTORY_SNAPSHOT.equals(plan.targetKey())) {
            var definition = plan.definition();
            try {
                snapshotId = snapshots.capture(tenantId, manual == null ? plan.runAccountId() : manual.accountId(),
                    definition.warehouseId(), scheduledAt == null ? repository.now(tenantId) : scheduledAt,
                    ZoneId.of(definition.timeZone()), manual);
            } catch (SecurityException denied) {
                if (manual != null) throw denied;
                throw new TargetDenied(plan.revision(), plan.nextTriggerAt(), scheduledAt, denied);
            } catch (ProtocolRejection denied) {
                if (manual != null || denied.status() != 403) throw denied;
                throw new TargetDenied(plan.revision(), plan.nextTriggerAt(), scheduledAt, denied);
            }
        }
        return repository.recordExecution(tenantId, plan, manual == null ? null : manual.accountId(),
            requestKey, scheduledAt, null, null, snapshotId);
    }

    private static final class TargetDenied extends RuntimeException {
        private final long revision;
        private final Instant cursor;
        private final Instant tick;

        private TargetDenied(long revision, Instant cursor, Instant tick, RuntimeException cause) {
            super(cause);
            this.revision = revision;
            this.cursor = cursor;
            this.tick = tick;
        }
    }

    private static Instant nextTrigger(Definition definition, Instant now) {
        return next(definition, now).filter(time -> !time.isAfter(MAX_START)).orElse(null);
    }

    private static Optional<Instant> next(Definition definition, Instant now) {
        return definition.dailyTime() == null ? rule(definition).nextAfter(now)
            : Optional.of(daily(definition).nextAfter(now));
    }

    private static Instant latest(Definition definition, Instant now) {
        return definition.dailyTime() == null ? rule(definition).latestAtOrBefore(now).orElseThrow()
            : daily(definition).latestAtOrBefore(now);
    }

    private static DailyTriggerRule daily(Definition definition) {
        return new DailyTriggerRule(ZoneId.of(definition.timeZone()), LocalTime.parse(definition.dailyTime()));
    }

    private static AnchoredTriggerRule rule(Definition definition) {
        return new AnchoredTriggerRule(definition.startsAt(), definition.intervalMinutes());
    }

    private static int pageOffset(int offset) {
        if (offset < 0) throw new Rejected(Rejection.INVALID);
        return offset;
    }
}
