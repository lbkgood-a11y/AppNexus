package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectReferences;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 已生效项目引用查询与下游合同保存复核应用服务。 */
public final class ProjectReferenceService implements ProjectReferences {
    private static final Map<String, String> LINE_NAMES = Map.of(
            "productName", "product:productId",
            "contractUnitName", "product-unit:contractUnitId",
            "standardUnitName", "product-unit:standardUnitId");

    private final AccessPlanning planning;
    private final ProjectReferenceQueries queries;
    private final ProjectNames names;

    /**
     * @param planning 统一权限规划
     * @param queries 项目引用查询端口
     * @param names 主数据展示名回填端口
     */
    public ProjectReferenceService(AccessPlanning planning, ProjectReferenceQueries queries, ProjectNames names) {
        this.planning = Objects.requireNonNull(planning);
        this.queries = Objects.requireNonNull(queries);
        this.names = Objects.requireNonNull(names);
    }

    /** {@inheritDoc} */
    @Override
    public Page effective(VerifiedTenantContext context, ReferenceQuery query) {
        validateQuery(query);
        return queries.effective(plan(context), query);
    }

    /** {@inheritDoc} */
    @Override
    public Selection require(VerifiedTenantContext context, UUID projectId, int expectedRevisionNo,
                             UUID lineKey, ReferenceQuery query) {
        if (projectId == null || expectedRevisionNo < 1) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "projectId", "项目标识与正整数版本号必填");
        }
        validateQuery(query);
        Selection selection = queries.require(plan(context), projectId, expectedRevisionNo, lineKey, query);
        if (selection.lines() != null && !selection.lines().isEmpty()) {
            names.enrich(context, selection.lines(), LINE_NAMES);
        }
        return selection;
    }

    private static void validateQuery(ReferenceQuery query) {
        if (query == null || query.businessDate() == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "businessDate", "业务日期必填");
        }
        if (query.side() != null && !query.side().isBlank()
                && !"PURCHASE".equals(query.side()) && !"SALES".equals(query.side())) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "side", "引用业务侧仅支持 PURCHASE 或 SALES");
        }
        if (query.page() < 1 || query.pageSize() < 1 || query.pageSize() > 200) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "page", "页码须从 1 开始，每页条数须在 1 至 200 之间");
        }
    }

    private AccessPlan plan(VerifiedTenantContext context) {
        if (context == null) {
            throw new Rejection(403, "PROJECT_ACCESS_DENIED");
        }
        return planning.plan(new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId()), PERMISSION, ReadTradeProjectsUseCase.RESOURCE);
    }
}
