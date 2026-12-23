package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectBusinessClock;
import com.appnexus.supplychain.project.application.project.ProjectLifecycle;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务项目生命周期写入适配器。锁定、范围授权、状态迁移、轮次记录与流程实例绑定均在同一事务内执行。
 */
public class MyBatisProjectLifecycle implements ProjectLifecycle {
    private final ProjectLifecycleMapper mapper;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;

    /**
     * @param mapper 生命周期 SQL 映射
     * @param access 统一行范围编译器
     * @param gate 同事务范围写入许可门禁
     */
    public MyBatisProjectLifecycle(ProjectLifecycleMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        this.mapper = mapper;
        this.access = access;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void submit(AccessPlan plan, UUID id, long version, TradeProject.Action purpose, UUID requestId,
                       SubmissionValidation validation, ApprovalStart start) {
        Map<String, Object> row = lock(plan, id);
        TradeProject head = ProjectRows.state(row);
        TradeProject next = transition(() -> head.submit(version, purpose));
        gate.authorize(plan, id);
        String tenant = tenant(plan);
        String project = id.toString();
        String revision = next.workingRevisionId().toString();
        Map<String, Object> content = mapper.lockRevision(tenant, project, revision);
        if (content == null || !"DRAFT".equals(content.get("revisionStatus"))) {
            throw stateConflict();
        }
        validation.validate(new Submission(next, content,
                mapper.purCategories(tenant, project, revision),
                mapper.saleCategories(tenant, project, revision)));
        if (mapper.freezeRevision(tenant, project, revision, actor(plan)) != 1) {
            throw stateConflict();
        }
        String operation = purpose == TradeProject.Action.CREATE ? "submit" : "submitChange";
        freezeAndBind(plan, id, version, next, purpose, revision, operation, null, null, start);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public UUID startChange(AccessPlan plan, UUID id, long version) {
        TradeProject head = ProjectRows.state(lock(plan, id));
        UUID target = UUID.randomUUID();
        transition(() -> head.startChange(version, target));
        gate.authorize(plan, id);
        String tenant = tenant(plan);
        String project = id.toString();
        String source = head.currentRevisionId().toString();
        String actor = actor(plan);
        if (mapper.copyRevision(tenant, project, target.toString(), source, actor) != 1) {
            throw stateConflict();
        }
        mapper.copyPurLines(tenant, project, target.toString(), source, actor);
        mapper.copySaleLines(tenant, project, target.toString(), source, actor);
        if (mapper.startChange(tenant, project, version, target.toString(), actor) != 1) {
            throw versionConflict();
        }
        return target;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void discardChange(AccessPlan plan, UUID id, long version) {
        TradeProject head = ProjectRows.state(lock(plan, id));
        transition(() -> head.discardChange(version));
        gate.authorize(plan, id);
        if (mapper.discardRevision(tenant(plan), id.toString(), head.workingRevisionId().toString(), actor(plan)) != 1) {
            throw stateConflict();
        }
        if (mapper.discardChange(tenant(plan), id.toString(), version, actor(plan)) != 1) {
            throw versionConflict();
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void terminate(AccessPlan plan, UUID id, long version, LocalDate terminationDate, String reason,
                          UUID requestId, ProjectBusinessClock clock, ApprovalStart start) {
        Map<String, Object> row = lock(plan, id);
        TradeProject head = ProjectRows.state(row);
        gate.authorize(plan, id);
        if (head.currentRevisionId() == null) {
            throw stateConflict();
        }
        Map<String, Object> current = mapper.lockRevision(tenant(plan), id.toString(), head.currentRevisionId().toString());
        if (current == null || !"EFFECTIVE".equals(current.get("revisionStatus"))) {
            throw stateConflict();
        }
        LocalDate today = clock.today(plan.subject().tenantId(), ProjectRows.instant(row.get("databaseNow")));
        LocalDate expiry = ProjectRows.date(current.get("expiryDate"));
        TradeProject next;
        try {
            next = head.terminate(version, terminationDate, reason, today, expiry);
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        } catch (IllegalArgumentException invalid) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "terminationDate", invalid.getMessage());
        }
        freezeAndBind(plan, id, version, next, TradeProject.Action.TERMINATION,
                head.currentRevisionId().toString(), "terminate",
                next.terminationDate(), next.terminationReason(), start);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void complete(AccessPlan plan, UUID id, long version) {
        TradeProject head = ProjectRows.state(lock(plan, id));
        transition(() -> head.complete(version));
        gate.authorize(plan, id);
        if (mapper.complete(tenant(plan), id.toString(), version, actor(plan)) != 1) {
            throw versionConflict();
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void reopen(AccessPlan plan, UUID id, long version, ProjectBusinessClock clock) {
        Map<String, Object> row = lock(plan, id);
        TradeProject head = ProjectRows.state(row);
        gate.authorize(plan, id);
        Map<String, Object> current = head.currentRevisionId() == null ? null
                : mapper.lockRevision(tenant(plan), id.toString(), head.currentRevisionId().toString());
        LocalDate today = clock.today(plan.subject().tenantId(), ProjectRows.instant(row.get("databaseNow")));
        LocalDate expiry = current == null ? null : ProjectRows.date(current.get("expiryDate"));
        TradeProject next = transition(() -> head.reopen(version, today, expiry));
        if (mapper.reopen(tenant(plan), id.toString(), version, next.status().name(), actor(plan)) != 1) {
            throw versionConflict();
        }
    }

    private void freezeAndBind(AccessPlan plan, UUID id, long version, TradeProject next,
                               TradeProject.Action purpose, String revision, String operation,
                               LocalDate terminationDate, String terminationReason, ApprovalStart start) {
        String tenant = tenant(plan);
        String project = id.toString();
        String actor = actor(plan);
        if (mapper.markSubmitting(tenant, project, version, purpose.name(), next.approvalRound(),
                terminationDate, terminationReason, actor) != 1) {
            throw versionConflict();
        }
        String instanceId = start.start(id, next.version(), operation);
        if (mapper.bindInstance(tenant, project, next.version(), instanceId, actor) != 1) {
            throw stateConflict();
        }
        mapper.insertApproval(tenant, project, UUID.randomUUID().toString(), next.approvalRound(),
                purpose.name(), revision, next.version(), instanceId, actor);
    }

    private Map<String, Object> lock(AccessPlan plan, UUID id) {
        Map<String, Object> row = mapper.lockHead(tenant(plan), id.toString(),
                MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD));
        if (row == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        return row;
    }

    private static TradeProject transition(Supplier<TradeProject> action) {
        try {
            return action.get();
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        }
    }

    private static String tenant(AccessPlan plan) {
        return plan.subject().tenantId().toString();
    }

    private static String actor(AccessPlan plan) {
        return plan.subject().accountId().toString();
    }

    private static Rejection stateConflict() {
        return new Rejection(409, "PROJECT_STATE_CONFLICT");
    }

    private static Rejection versionConflict() {
        return new Rejection(409, "PROJECT_VERSION_CONFLICT");
    }
}
