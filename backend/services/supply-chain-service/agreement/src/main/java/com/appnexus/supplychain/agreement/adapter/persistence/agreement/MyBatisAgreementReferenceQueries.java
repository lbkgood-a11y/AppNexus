package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences.*;
import com.appnexus.supplychain.agreement.application.agreement.AgreementReferenceQueries;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** 消费统一引用计划；列表和总数共享读事务，复核通过共享锁保护当前修订。 */
public class MyBatisAgreementReferenceQueries implements AgreementReferenceQueries {
    private final AgreementReferenceMapper mapper;
    private final RowAccessControl access;

    /** @param mapper 固定引用查询 @param access 平台参数化范围编译器 */
    public MyBatisAgreementReferenceQueries(AgreementReferenceMapper mapper, RowAccessControl access) {
        this.mapper = mapper;
        this.access = access;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Page effective(AccessPlan plan, ReferenceQuery query) {
        var predicate = MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD);
        String tenant = plan.subject().tenantId().toString();
        String partner = query.partnerId().toString();
        long total = mapper.count(tenant, query, partner, predicate);
        return new Page(total <= query.offset() ? List.of() : mapper.list(tenant, query, partner, query.offset(), predicate), total);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public Selection require(AccessPlan plan, UUID agreementId, int expectedRevisionNo, UUID lineKey, ReferenceQuery query) {
        var predicate = MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD);
        String tenant = plan.subject().tenantId().toString();
        String partner = query.partnerId().toString();
        String id = agreementId.toString();
        var row = mapper.lockCurrent(tenant, id, query, partner, predicate);
        if (row == null) throw unavailable();
        if (((Number) row.get("revisionNo")).intValue() != expectedRevisionNo) {
            throw new Rejection(409, "AGREEMENT_VERSION_CONFLICT");
        }
        var lines = mapper.lines(tenant, id, query, partner, lineKey == null ? null : lineKey.toString(), predicate);
        if (lineKey != null && lines.isEmpty()) throw unavailable();
        return new Selection(row, lines);
    }

    private static Rejection unavailable() {
        return new Rejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE");
    }
}
