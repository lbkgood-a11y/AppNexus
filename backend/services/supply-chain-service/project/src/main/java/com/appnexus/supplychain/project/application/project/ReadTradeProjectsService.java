package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 供应链业务项目查询应用服务，统一执行 list 权限规划并批量回填引用展示名称。 */
public final class ReadTradeProjectsService implements ReadTradeProjectsUseCase {
    private static final Map<String, String> HEAD_NAMES = Map.of(
            "customerName", "partner:customerId",
            "supplierName", "partner:supplierId",
            "trusterName", "partner:trusterId");
    private static final Map<String, String> LINE_NAMES = Map.of(
            "productName", "product:productId",
            "contractUnitName", "product-unit:contractUnitId",
            "standardUnitName", "product-unit:standardUnitId");

    private final AccessPlanning planning;
    private final ProjectQueries queries;
    private final ProjectNames names;

    /**
     * @param planning 统一权限规划
     * @param queries 项目读端口
     * @param names 主数据展示名批量回填端口
     */
    public ReadTradeProjectsService(AccessPlanning planning, ProjectQueries queries, ProjectNames names) {
        this.planning = Objects.requireNonNull(planning);
        this.queries = Objects.requireNonNull(queries);
        this.names = Objects.requireNonNull(names);
    }

    /** {@inheritDoc} */
    @Override
    public Page list(VerifiedTenantContext context, Filter filter) {
        if (filter == null || filter.page() < 1 || filter.pageSize() < 1 || filter.pageSize() > 200) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "page", "页码须从 1 开始，每页条数须在 1 至 200 之间");
        }
        return queries.list(plan(context), filter);
    }

    /** {@inheritDoc} */
    @Override
    public Detail detail(VerifiedTenantContext context, UUID id) {
        if (id == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "id", "项目标识必填");
        }
        Detail detail = queries.detail(plan(context), id);
        enrichRevision(context, detail.current());
        enrichRevision(context, detail.working());
        return detail;
    }

    /** {@inheritDoc} */
    @Override
    public List<Map<String, Object>> revisions(VerifiedTenantContext context, UUID id) {
        if (id == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "id", "项目标识必填");
        }
        return queries.revisions(plan(context), id);
    }

    /** {@inheritDoc} */
    @Override
    public Revision revision(VerifiedTenantContext context, UUID id, int revisionNo) {
        if (id == null || revisionNo < 1) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "revisionNo", "修订版本号须为正整数");
        }
        Revision revision = queries.revision(plan(context), id, revisionNo);
        enrichRevision(context, revision);
        return revision;
    }

    /** {@inheritDoc} */
    @Override
    public List<Map<String, Object>> approvals(VerifiedTenantContext context, UUID id) {
        if (id == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "id", "项目标识必填");
        }
        return queries.approvals(plan(context), id);
    }

    private void enrichRevision(VerifiedTenantContext context, Revision revision) {
        if (revision == null) {
            return;
        }
        if (revision.header() != null && !revision.header().isEmpty()) {
            names.enrich(context, List.of(revision.header()), HEAD_NAMES);
        }
        if (revision.purLines() != null && !revision.purLines().isEmpty()) {
            names.enrich(context, revision.purLines(), LINE_NAMES);
        }
        if (revision.saleLines() != null && !revision.saleLines().isEmpty()) {
            names.enrich(context, revision.saleLines(), LINE_NAMES);
        }
    }

    private AccessPlan plan(VerifiedTenantContext context) {
        if (context == null) {
            throw new Rejection(403, "PROJECT_ACCESS_DENIED");
        }
        return planning.plan(new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId()), LIST_PERMISSION, RESOURCE);
    }
}
