package com.appnexus.platform.configuration.internal.application.scheduledtask;

import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.internal.domain.scheduledtask.AnchoredTriggerRule;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 协调调度、游标和执行记录。自动和立即执行通过同一计划锁串行。 */
public final class ScheduledTaskService implements ScheduledTaskManagement {
    private static final UUID SCAN_SCOPE = new UUID(0, 0);
    private static final String READ = "configuration.scheduledtask:read";
    private static final String MANAGE = "configuration.scheduledtask:manage";
    private static final String RUN = "configuration.scheduledtask:run";
    private static final Instant MIN_START = Instant.parse("1970-01-01T00:01:00Z");
    private static final Instant MAX_START = Instant.parse("2038-01-19T03:14:00Z");
    private final ScheduledTaskRepository repository;

    /** @param repository 固定存储与可信同连接事务端口 */
    public ScheduledTaskService(ScheduledTaskRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<Plan> plans(VerifiedTenantContext context, int offset) {
        return repository.userTransaction(context, READ, () -> repository.plans(context.tenantId(), pageOffset(offset)));
    }

    @Override
    public Plan create(VerifiedTenantContext context, Definition definition) {
        return repository.userTransaction(context, MANAGE,
            () -> repository.insert(context.tenantId(), context.accountId(), validate(definition)));
    }

    @Override
    public Plan update(VerifiedTenantContext context, UUID id, long revision, Definition definition) {
        return repository.userTransaction(context, MANAGE, () -> {
            var current = locked(context.tenantId(), id, revision);
            return save(context, current, validate(definition), current.enabled());
        });
    }

    @Override
    public Plan enable(VerifiedTenantContext context, UUID id, long revision, boolean enabled) {
        return repository.userTransaction(context, MANAGE, () -> {
            var current = locked(context.tenantId(), id, revision);
            return current.enabled() == enabled ? current : save(context, current, current.definition(), enabled);
        });
    }

    @Override
    public List<Instant> preview(VerifiedTenantContext context, Definition definition) {
        return repository.userTransaction(context, MANAGE, () -> {
            var trigger = rule(validate(definition));
            var times = new ArrayList<Instant>();
            var next = trigger.nextAfter(repository.now(context.tenantId()));
            while (next.isPresent() && times.size() < 5 && !next.get().isAfter(MAX_START)) {
                times.add(next.get());
                next = trigger.nextAfter(next.get());
            }
            return List.copyOf(times);
        });
    }

    @Override
    public Run run(VerifiedTenantContext context, UUID id, UUID requestKey) {
        if (requestKey == null) throw new Rejected(Rejection.INVALID);
        return repository.userTransaction(context, RUN, () -> {
            var plan = repository.plan(context.tenantId(), id, true).orElseThrow(() -> new Rejected(Rejection.MISSING));
            return repository.manualRun(context.tenantId(), id, context.accountId(), requestKey)
                .orElseGet(() -> repository.executeDatabaseCheck(context.tenantId(), plan, context.accountId(),
                    requestKey, null, null, null));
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
        for (var key : keys) repository.scanTransaction(key.tenantId(), () -> {
            var plan = repository.plan(key.tenantId(), key.planId(), true).orElse(null);
            if (plan == null || !plan.enabled() || plan.nextTriggerAt() == null) return null;
            var now = repository.now(key.tenantId());
            var skippedFrom = plan.nextTriggerAt();
            if (skippedFrom.isAfter(now)) return null;
            var trigger = rule(plan.definition());
            var latest = trigger.latestAtOrBefore(now).orElseThrow();

            // 首版默认不补跑。60 秒内的最近到期时刻容纳正常扫描抖动，历史时段合并留痕。
            if (!latest.isAfter(now.minusSeconds(60))) {
                repository.executeDatabaseCheck(key.tenantId(), plan, null, null, latest, skippedFrom, "MISSED_WINDOW");
            } else {
                if (skippedFrom.isBefore(latest)) {
                    var previous = trigger.latestAtOrBefore(latest.minusNanos(1)).orElseThrow();
                    repository.executeDatabaseCheck(key.tenantId(), plan, null, null, previous, skippedFrom, "MISSED_WINDOW");
                }
                repository.executeDatabaseCheck(key.tenantId(), plan, null, null, latest, null, null);
            }
            repository.advance(key.tenantId(), key.planId(), nextTrigger(trigger, now));
            return null;
        });
    }

    private Plan locked(UUID tenantId, UUID id, long revision) {
        var current = repository.plan(tenantId, id, true).orElseThrow(() -> new Rejected(Rejection.MISSING));
        if (current.revision() != revision) throw new Rejected(Rejection.CONFLICT);
        return current;
    }

    private Plan save(VerifiedTenantContext context, Plan current, Definition definition, boolean enabled) {
        var next = enabled ? nextTrigger(rule(definition), repository.now(context.tenantId())) : null;
        if (enabled && next == null) throw new Rejected(Rejection.INVALID);
        return repository.save(context.tenantId(), context.accountId(), new Plan(current.id(), definition,
            enabled, current.revision() + 1, next, null, null, null, null));
    }

    private static Definition validate(Definition definition) {
        if (definition == null || definition.name() == null || definition.name().isBlank()
                || definition.name().strip().length() > 120 || definition.startsAt() == null
                || definition.startsAt().isBefore(MIN_START) || definition.startsAt().isAfter(MAX_START)
                || definition.intervalMinutes() < 0 || definition.intervalMinutes() > 525600) {
            throw new Rejected(Rejection.INVALID);
        }
        try {
            rule(definition);
        } catch (IllegalArgumentException invalid) {
            throw new Rejected(Rejection.INVALID);
        }
        return new Definition(definition.name().strip(), definition.startsAt(), definition.intervalMinutes());
    }

    private static Instant nextTrigger(AnchoredTriggerRule trigger, Instant now) {
        return trigger.nextAfter(now).filter(time -> !time.isAfter(MAX_START)).orElse(null);
    }

    private static AnchoredTriggerRule rule(Definition definition) {
        return new AnchoredTriggerRule(definition.startsAt(), definition.intervalMinutes());
    }

    private static int pageOffset(int offset) {
        if (offset < 0) throw new Rejected(Rejection.INVALID);
        return offset;
    }
}
