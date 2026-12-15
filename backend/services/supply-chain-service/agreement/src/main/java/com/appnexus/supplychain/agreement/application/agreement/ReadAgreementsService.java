package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 每次读取均解析当前主体的操作计划，详情、版本与审批无法跳过列表权限。 */
public final class ReadAgreementsService implements ReadAgreementsUseCase {
    private static final Set<String> SORTS = Set.of("agreementNo", "effectiveDate", "updatedAt");
    private final AccessPlanning planning;
    private final AgreementQueries queries;
    private final AgreementNames names;

    /** @param planning 权威授权入口 @param queries 消费同一计划的存储适配器 @param names 主数据授权回填来源 */
    public ReadAgreementsService(AccessPlanning planning, AgreementQueries queries, AgreementNames names) {
        this.planning = planning;
        this.queries = queries;
        this.names = names;
    }

    /** {@inheritDoc} */
    @Override
    public Page list(VerifiedTenantContext context, Filter filter) {
        AccessPlan plan = plan(context);
        if (filter.page() < 1 || filter.pageSize() < 1 || filter.pageSize() > 200
                || !SORTS.contains(filter.sort()) || (filter.keyword() != null && filter.keyword().length() > 100)
                || (filter.effectiveFrom() != null && filter.effectiveTo() != null
                    && filter.effectiveFrom().isAfter(filter.effectiveTo()))) {
            throw new Rejection(400, "AGREEMENT_INVALID");
        }
        requireEnum(AgreementRevision.Type.class, filter.agreementType(), "AGREEMENT_TYPE_UNSUPPORTED");
        if (filter.status() != null) requireEnum(Agreement.Status.class, filter.status(), "AGREEMENT_INVALID");
        if (filter.pendingAction() != null) requireEnum(Agreement.Action.class, filter.pendingAction(), "AGREEMENT_INVALID");
        var page = queries.list(plan, filter);
        return new Page(names.resolve(context, page.rows()), page.total());
    }

    /** {@inheritDoc} */
    @Override public Detail detail(VerifiedTenantContext context, UUID id) {
        var detail = queries.detail(plan(context), id);
        return new Detail(enrich(context, detail.header()), enrich(context, detail.current()),
                enrich(context, detail.working()));
    }

    /** {@inheritDoc} */
    @Override public List<Map<String, Object>> revisions(VerifiedTenantContext context, UUID id) {
        return queries.revisions(plan(context), id);
    }

    /** {@inheritDoc} */
    @Override public Revision revision(VerifiedTenantContext context, UUID id, int revisionNo) {
        if (revisionNo < 1) throw new Rejection(400, "AGREEMENT_INVALID");
        return enrich(context, queries.revision(plan(context), id, revisionNo));
    }

    /** {@inheritDoc} */
    @Override public List<Map<String, Object>> approvals(VerifiedTenantContext context, UUID id) {
        return queries.approvals(plan(context), id);
    }

    private Revision enrich(VerifiedTenantContext context, Revision revision) {
        return revision == null ? null : new Revision(enrich(context, revision.header()),
                names.resolve(context, revision.lines()), revision.settlements(), revision.terms());
    }

    private Map<String, Object> enrich(VerifiedTenantContext context, Map<String, Object> row) {
        return names.resolve(context, List.of(row)).getFirst();
    }

    private AccessPlan plan(VerifiedTenantContext context) {
        if (context == null) throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        var subject = new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId());
        return planning.plan(subject, LIST_PERMISSION, RESOURCE);
    }

    private static <T extends Enum<T>> void requireEnum(Class<T> type, String value, String code) {
        try {
            Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new Rejection(400, code);
        }
    }
}
