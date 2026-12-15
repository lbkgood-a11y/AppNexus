package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftDeletion;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.transaction.annotation.Transactional;

/** 锁定并验证原记录后签发单记录许可，按外键顺序在同一事务移除协议草稿。 */
public class MyBatisAgreementDraftDeletion implements AgreementDraftDeletion {
    private final AgreementDraftDeletionMapper mapper;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;

    /** @param mapper 草稿写语句 @param access 统一行范围编译 @param gate 事务范围写入许可 */
    public MyBatisAgreementDraftDeletion(AgreementDraftDeletionMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        this.mapper = mapper;
        this.access = access;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void remove(AccessPlan plan, UUID id, long version, Consumer<Agreement> validate) {
        String tenant = plan.subject().tenantId().toString();
        String agreement = id.toString();
        var row = mapper.lock(tenant, agreement, MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD));
        if (row == null) throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        validate.accept(AgreementRows.state(row));
        gate.authorize(plan, id);
        if (mapper.unlink(tenant, agreement, version) != 1) throw versionConflict();
        mapper.approvals(tenant, agreement);
        mapper.lines(tenant, agreement);
        mapper.settlements(tenant, agreement);
        mapper.terms(tenant, agreement);
        mapper.revisions(tenant, agreement);
        if (mapper.head(tenant, agreement, version) != 1) throw versionConflict();
    }

    private static Rejection versionConflict() {
        return new Rejection(409, "AGREEMENT_VERSION_CONFLICT");
    }
}
