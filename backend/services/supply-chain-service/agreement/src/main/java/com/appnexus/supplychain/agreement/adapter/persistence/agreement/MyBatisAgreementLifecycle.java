package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementBusinessClock;
import com.appnexus.supplychain.agreement.application.agreement.AgreementLifecycle;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * 协议生命周期写入适配器。锁定、范围核对、状态迁移、审批轮次、流程启动和实例绑定都在同一事务内完成；
 * 提交校验或流程启动失败时整笔回滚，不留下审批轮次、实例或冻结状态。
 */
public class MyBatisAgreementLifecycle implements AgreementLifecycle {
    private final AgreementLifecycleMapper mapper;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;

    /** @param mapper 生命周期语句 @param access 统一行范围编译 @param gate 事务范围写入许可 */
    public MyBatisAgreementLifecycle(AgreementLifecycleMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        this.mapper = mapper;
        this.access = access;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void submit(AccessPlan plan, UUID id, long version, Agreement.Action purpose, UUID requestId,
                       SubmissionValidation validation, ApprovalStart start) {
        String agreement = id.toString();
        var row = lock(plan, agreement);
        var head = AgreementRows.state(row);
        Agreement next = transition(() -> head.submit(version, purpose));
        gate.authorize(plan, id);
        String revision = next.workingRevisionId().toString();
        var content = mapper.lockRevision(tenant(plan), agreement, revision);
        if (content == null || !"DRAFT".equals(content.get("revisionStatus"))) {
            throw stateConflict();
        }
        validation.validate(new Submission(next,
                AgreementRevision.Type.valueOf((String) row.get("agreementType")), content,
                mapper.lines(tenant(plan), agreement, revision),
                mapper.settlements(tenant(plan), agreement, revision)));
        String operation = purpose == Agreement.Action.CREATE ? "submit" : "submitChange";
        freezeAndStart(plan, agreement, version, next, purpose, revision, operation, null, null, start);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public UUID startChange(AccessPlan plan, UUID id, long version) {
        String agreement = id.toString();
        var head = AgreementRows.state(lock(plan, agreement));
        UUID revision = UUID.randomUUID();
        transition(() -> head.startChange(version, revision));
        gate.authorize(plan, id);
        String source = head.currentRevisionId().toString();
        String tenant = tenant(plan);
        String actor = actor(plan);
        if (mapper.copyRevision(tenant, agreement, revision.toString(), source, actor) != 1) {
            throw stateConflict();
        }
        mapper.copyLines(tenant, agreement, revision.toString(), source, actor);
        mapper.copySettlements(tenant, agreement, revision.toString(), source, actor);
        mapper.copyTerms(tenant, agreement, revision.toString(), source, actor);
        if (mapper.startChange(tenant, agreement, version, revision.toString(), actor) != 1) {
            throw versionConflict();
        }
        return revision;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void discardChange(AccessPlan plan, UUID id, long version) {
        String agreement = id.toString();
        var head = AgreementRows.state(lock(plan, agreement));
        transition(() -> head.discardChange(version));
        gate.authorize(plan, id);
        if (mapper.discardRevision(tenant(plan), agreement, head.workingRevisionId().toString(), actor(plan)) != 1) {
            throw stateConflict();
        }
        if (mapper.discardChange(tenant(plan), agreement, version, actor(plan)) != 1) {
            throw versionConflict();
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void terminate(AccessPlan plan, UUID id, long version, LocalDate terminationDate, String reason,
                          UUID requestId, AgreementBusinessClock clock, ApprovalStart start) {
        String agreement = id.toString();
        var row = lock(plan, agreement);
        var head = AgreementRows.state(row);
        if (head.currentRevisionId() == null) {
            throw stateConflict();
        }
        // lockRevision 绑定了单记录写入范围许可，必须在读取当前生效修订前签发同一协议的事务许可。
        gate.authorize(plan, id);
        var current = mapper.lockRevision(tenant(plan), agreement, head.currentRevisionId().toString());
        if (current == null || !"EFFECTIVE".equals(current.get("revisionStatus"))) {
            throw stateConflict();
        }
        LocalDate today = clock.today(plan.subject().tenantId(), AgreementRows.instant(row.get("databaseNow")));
        LocalDate expiry = AgreementRows.date(current.get("expiryDate"));
        Agreement next;
        try {
            next = head.terminate(version, terminationDate, reason, today, expiry);
        } catch (Agreement.Conflict conflict) {
            throw new Rejection(409, conflict.code());
        } catch (IllegalArgumentException invalid) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", "terminationDate", invalid.getMessage());
        }
        freezeAndStart(plan, agreement, version, next, Agreement.Action.TERMINATION, null, "terminate",
                next.terminationDate(), next.terminationReason(), start);
    }

    /**
     * 冻结协议头和工作修订、登记审批轮次、启动流程实例并绑定。冻结后的版本即审批依据版本，
     * 绑定实例不再推进版本，保证公共桥接按同一版本核对。
     */
    private void freezeAndStart(AccessPlan plan, String agreement, long version, Agreement next,
                                Agreement.Action purpose, String revision, String operation,
                                LocalDate terminationDate, String reason, ApprovalStart start) {
        String tenant = tenant(plan);
        String actor = actor(plan);
        if (mapper.freeze(tenant, agreement, version, actor, purpose.name(), next.approvalRound(),
                terminationDate, reason) != 1) {
            throw versionConflict();
        }
        if (revision != null && mapper.submitRevision(tenant, agreement, revision, actor) != 1) {
            throw stateConflict();
        }
        long basis = next.version();
        mapper.insertApproval(tenant, UUID.randomUUID().toString(), agreement, next.approvalRound(),
                purpose.name(), revision, basis, actor);
        String instance = start.start(operation, basis);
        if (mapper.bindHead(tenant, agreement, instance, actor, next.approvalRound()) != 1
                || mapper.bindApproval(tenant, agreement, instance, next.approvalRound()) != 1) {
            throw stateConflict();
        }
    }

    private Map<String, Object> lock(AccessPlan plan, String agreement) {
        var row = mapper.lock(tenant(plan), agreement,
                MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD));
        if (row == null) {
            throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        }
        return row;
    }

    private static Agreement transition(java.util.function.Supplier<Agreement> state) {
        try {
            return state.get();
        } catch (Agreement.Conflict conflict) {
            throw new Rejection(409, conflict.code());
        }
    }

    private static String tenant(AccessPlan plan) {
        return plan.subject().tenantId().toString();
    }

    private static String actor(AccessPlan plan) {
        return plan.subject().accountId().toString();
    }

    private static Rejection stateConflict() {
        return new Rejection(409, "AGREEMENT_STATE_CONFLICT");
    }

    private static Rejection versionConflict() {
        return new Rejection(409, "AGREEMENT_VERSION_CONFLICT");
    }
}
