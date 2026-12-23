package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.project.api.project.ProjectReferences.Page;
import com.appnexus.supplychain.project.api.project.ProjectReferences.ReferenceQuery;
import com.appnexus.supplychain.project.api.project.ProjectReferences.Selection;
import com.appnexus.supplychain.project.application.project.ProjectReferenceQueries;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * 已生效项目引用查询适配器，执行独立 {@code reference} 行范围与字段保护。
 */
public class MyBatisProjectReferenceQueries implements ProjectReferenceQueries {
    private final ProjectReferenceMapper mapper;
    private final RowAccessControl access;

    /** @param mapper 引用查询 SQL 映射 @param access 统一行范围编译器 */
    public MyBatisProjectReferenceQueries(ProjectReferenceMapper mapper, RowAccessControl access) {
        this.mapper = mapper;
        this.access = access;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Page effective(AccessPlan plan, ReferenceQuery query) {
        Predicate predicate = MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD);
        String tenant = plan.subject().tenantId().toString();
        long total = mapper.count(tenant, query, predicate);
        List<Map<String, Object>> rows = total <= query.offset() ? List.of()
                : mapper.list(tenant, query, query.offset(), predicate).stream()
                        .map(row -> MyBatisProjectQueries.project(row, plan)).toList();
        return new Page(rows, total);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Selection require(AccessPlan plan, UUID projectId, int expectedRevisionNo,
                             UUID lineKey, ReferenceQuery query) {
        String tenant = plan.subject().tenantId().toString();
        Predicate headPredicate = MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD);
        Map<String, Object> head = mapper.requireHead(tenant, projectId.toString(), expectedRevisionNo, query, headPredicate);
        if (head == null) {
            throw new Rejection(400, "PROJECT_REFERENCE_UNAVAILABLE");
        }
        List<Map<String, Object>> lines = List.of();
        if (query.side() != null && !query.side().isBlank()) {
            Predicate revPredicate = MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.REVISION);
            String revId = head.get("revisionId").toString();
            String lineKeyText = lineKey == null ? null : lineKey.toString();
            lines = ("PURCHASE".equals(query.side())
                    ? mapper.purLines(tenant, revId, lineKeyText, revPredicate)
                    : mapper.saleLines(tenant, revId, lineKeyText, revPredicate))
                    .stream().map(row -> MyBatisProjectQueries.project(row, plan)).toList();
            if (lineKey != null && lines.isEmpty()) {
                throw new Rejection(400, "PROJECT_REFERENCE_UNAVAILABLE");
            }
        }
        return new Selection(MyBatisProjectQueries.project(head, plan), lines);
    }
}
