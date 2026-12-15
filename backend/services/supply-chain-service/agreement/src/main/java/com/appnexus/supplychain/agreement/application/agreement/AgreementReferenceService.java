package com.appnexus.supplychain.agreement.application.agreement;

import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import java.util.Set;
import java.util.UUID;

/** 每次选择及复核均重新取得引用操作计划，并使用相同业务筛选条件。 */
public final class AgreementReferenceService implements AgreementReferences {
    private static final Set<String> SIDES = Set.of("PURCHASE", "SALES");
    private static final Set<String> TYPES = Set.of("PURCHASE", "SALES", "TRIPARTITE");
    private final AccessPlanning planning;
    private final AgreementReferenceQueries queries;

    /** @param planning 公共权威授权入口 @param queries 执行引用范围的查询端口 */
    public AgreementReferenceService(AccessPlanning planning, AgreementReferenceQueries queries) {
        this.planning = planning;
        this.queries = queries;
    }

    /** {@inheritDoc} */
    @Override
    public Page effective(VerifiedTenantContext context, ReferenceQuery query) {
        return queries.effective(plan(context, query), query);
    }

    /** {@inheritDoc} */
    @Override
    public Selection require(VerifiedTenantContext context, UUID agreementId, int expectedRevisionNo,
                             UUID lineKey, ReferenceQuery query) {
        AccessPlan plan = plan(context, query);
        if (agreementId == null || expectedRevisionNo < 1) throw new Rejection(400, "AGREEMENT_INVALID");
        return queries.require(plan, agreementId, expectedRevisionNo, lineKey, query);
    }

    private AccessPlan plan(VerifiedTenantContext context, ReferenceQuery query) {
        if (context == null) throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        var plan = planning.plan(new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId()), PERMISSION, RESOURCE);
        if (query == null || query.side() == null || !SIDES.contains(query.side()) || query.partnerId() == null
                || query.businessDate() == null || query.page() < 1 || query.pageSize() < 1 || query.pageSize() > 200
                || (query.keyword() != null && query.keyword().length() > 100)
                || (query.agreementType() != null && !TYPES.contains(query.agreementType()))) {
            throw new Rejection(400, "AGREEMENT_INVALID");
        }
        return plan;
    }
}
