package com.appnexus.supplychain.project.adapter.persistence.project;

import static com.appnexus.platform.authorization.DataGrantRules.ValueType.TEXT;
import static com.appnexus.platform.authorization.DataGrantRules.ValueType.UUID;
import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjects.DataAccessExecutor;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.FieldSecurity;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.RowAccessControl.Column;
import com.appnexus.platform.authorization.RowAccessControl.Mapping;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Detail;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Filter;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Page;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Revision;
import com.appnexus.supplychain.project.application.project.ProjectQueries;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务项目持久化查询与统一行范围执行器（注册为 {@link DataAccessExecutor}）。
 */
public class MyBatisProjectQueries implements ProjectQueries, DataAccessExecutor {
    static final Mapping HEAD = mapping("p");
    static final Mapping REVISION = mapping("r");
    private static final List<String> SENSITIVE_FIELDS = List.of(
            "purchaseAmount", "purchaseLocalAmount", "purchaseReport1Amount", "purchaseReport2Amount",
            "salesAmount", "salesLocalAmount", "salesReport1Amount", "salesReport2Amount",
            "brightCmsRate", "brightCmsPrice", "brightCmsAmt", "brightCmsLocalAmt", "brightCmsReport1Amt", "brightCmsReport2Amt",
            "darkCmsRate", "darkCmsPrice", "darkCmsAmt", "darkCmsLocalAmt", "darkCmsReport1Amt", "darkCmsReport2Amt",
            "fobAmt", "fobLocalAmt", "fobReport1Amt", "fobReport2Amt",
            "cifAmt", "cifLocalAmt", "cifReport1Amt", "cifReport2Amt");

    private final ProjectQueryMapper mapper;
    private final RowAccessControl access;

    /** @param mapper 查询语句映射 @param access 统一行范围编译器 */
    public MyBatisProjectQueries(ProjectQueryMapper mapper, RowAccessControl access) {
        this.mapper = mapper;
        this.access = access;
    }

    /** {@inheritDoc} */
    @Override
    public Set<String> enforcedResources() {
        return Set.of(RESOURCE);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Page list(AccessPlan plan, Filter filter) {
        Predicate predicate = scopedPredicate(access, plan, HEAD);
        String tenant = tenant(plan);
        long total = mapper.count(tenant, filter, predicate);
        List<Map<String, Object>> rows = total <= filter.offset() ? List.of()
                : mapper.list(tenant, filter, filter.offset(), predicate).stream()
                        .map(row -> project(row, plan)).toList();
        return new Page(rows, total);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Detail detail(AccessPlan plan, UUID id) {
        Map<String, Object> head = requireHead(plan, id);
        Predicate predicate = scopedPredicate(access, plan, REVISION);
        return new Detail(
                project(head, plan),
                selected(plan, id, head.get("currentRevisionId"), predicate),
                selected(plan, id, head.get("workingRevisionId"), predicate));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> revisions(AccessPlan plan, UUID id) {
        requireHead(plan, id);
        return mapper.revisions(tenant(plan), id.toString(), scopedPredicate(access, plan, REVISION)).stream()
                .map(row -> project(row, plan)).toList();
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Revision revision(AccessPlan plan, UUID id, int revisionNo) {
        requireHead(plan, id);
        Predicate predicate = scopedPredicate(access, plan, REVISION);
        Map<String, Object> row = mapper.version(tenant(plan), id.toString(), revisionNo, predicate);
        if (row == null) {
            throw denied();
        }
        return contents(plan, id, row, predicate);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> approvals(AccessPlan plan, UUID id) {
        requireHead(plan, id);
        return mapper.approvals(tenant(plan), id.toString(), scopedPredicate(access, plan, HEAD));
    }

    private Map<String, Object> requireHead(AccessPlan plan, UUID id) {
        Map<String, Object> head = mapper.head(tenant(plan), id.toString(), scopedPredicate(access, plan, HEAD));
        if (head == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        return head;
    }

    private Revision selected(AccessPlan plan, UUID id, Object revisionId, Predicate predicate) {
        if (revisionId == null) {
            return null;
        }
        Map<String, Object> row = mapper.revisionById(tenant(plan), id.toString(), revisionId.toString(), predicate);
        return row == null ? null : contents(plan, id, row, predicate);
    }

    private Revision contents(AccessPlan plan, UUID id, Map<String, Object> row, Predicate predicate) {
        String tenant = tenant(plan);
        String projectId = id.toString();
        String revId = row.get("id").toString();
        List<Map<String, Object>> pur = mapper.purLines(tenant, projectId, revId, predicate).stream()
                .map(line -> project(line, plan)).toList();
        List<Map<String, Object>> sale = mapper.saleLines(tenant, projectId, revId, predicate).stream()
                .map(line -> project(line, plan)).toList();
        return new Revision(project(row, plan), pur, sale);
    }

    /** 字段保护投影：隐藏字段从响应中剔除，SQL DATE 按业务日输出 YYYY-MM-DD。 */
    static Map<String, Object> project(Map<String, Object> row, AccessPlan plan) {
        Map<String, Object> copy = new LinkedHashMap<>(row.size());
        row.forEach((key, value) -> {
            if (value instanceof java.sql.Date sqlDate) {
                copy.put(key, sqlDate.toLocalDate().toString());
            } else if (value instanceof java.time.LocalDate localDate) {
                copy.put(key, localDate.toString());
            } else {
                copy.put(key, value);
            }
        });
        for (String field : SENSITIVE_FIELDS) {
            if (plan.fields().get(field) == FieldSecurity.Mode.HIDDEN) {
                copy.remove(field);
            }
        }
        return copy;
    }

    static Predicate scopedPredicate(RowAccessControl access, AccessPlan plan, Mapping mapping) {
        Predicate predicate = access.predicate(plan, mapping);
        return new Predicate(predicate.sql(), predicate.parameters(), plan);
    }

    static Mapping mapping(String alias) {
        return new Mapping(RESOURCE, new Column("p.id", UUID), new Column(alias + ".department_id", UUID),
                Map.of(
                        "companyId", new Column(alias + ".company_id", UUID),
                        "departmentId", new Column(alias + ".department_id", UUID),
                        "staffId", new Column(alias + ".staff_id", UUID),
                        "projectKind", new Column("p.project_kind", TEXT),
                        "tradeType", new Column(alias + ".trade_type", TEXT),
                        "createdBy", new Column("p.created_by", UUID)));
    }

    private static String tenant(AccessPlan plan) {
        return plan.subject().tenantId().toString();
    }

    private static Rejection denied() {
        return new Rejection(403, "PROJECT_ACCESS_DENIED");
    }
}
