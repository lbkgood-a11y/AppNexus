package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import static com.appnexus.platform.authorization.DataGrantRules.ValueType.TEXT;
import static com.appnexus.platform.authorization.DataGrantRules.ValueType.UUID;
import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjects.DataAccessExecutor;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.FieldSecurity;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.RowAccessControl.Column;
import com.appnexus.platform.authorization.RowAccessControl.Mapping;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.*;
import com.appnexus.supplychain.agreement.application.agreement.AgreementQueries;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/** 持久化读取执行器。列表与总数及版次内容读取分别在同一只读事务内完成。 */
public class MyBatisAgreementQueries implements AgreementQueries, DataAccessExecutor {
    static final Mapping HEAD = mapping("a");
    private static final Mapping REVISION = mapping("r");
    private static final List<String> AMOUNTS = List.of("purchaseAmount", "salesAmount",
            "purchaseLocalAmount", "purchaseReport1Amount", "purchaseReport2Amount",
            "salesLocalAmount", "salesReport1Amount", "salesReport2Amount",
            "amount", "localAmount", "report1Amount", "report2Amount");
    private final AgreementQueryMapper mapper;
    private final RowAccessControl access;

    /** @param mapper SQL 执行点 @param access 公共规则编译器，不能用请求值替换谓词或列映射 */
    public MyBatisAgreementQueries(AgreementQueryMapper mapper, RowAccessControl access) {
        this.mapper = mapper;
        this.access = access;
    }

    /** {@inheritDoc} */
    @Override public Set<String> enforcedResources() {
        return Set.of(RESOURCE);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Page list(AccessPlan plan, Filter filter) {
        var predicate = scopedPredicate(access, plan, HEAD);
        String tenant = tenant(plan);
        long total = mapper.count(tenant, filter, predicate);
        var rows = total <= filter.offset() ? List.<Map<String, Object>>of()
                : mapper.list(tenant, filter, filter.offset(), predicate).stream()
                    .map(row -> project(row, plan)).toList();
        return new Page(rows, total);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Detail detail(AccessPlan plan, UUID id) {
        var head = requireHead(plan, id);
        var predicate = scopedPredicate(access, plan, REVISION);
        return new Detail(project(head, plan), selected(plan, id, head.get("currentRevisionId"), predicate),
                selected(plan, id, head.get("workingRevisionId"), predicate));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> revisions(AccessPlan plan, UUID id) {
        requireHead(plan, id);
        return mapper.revisions(tenant(plan), id.toString(), scopedPredicate(access, plan, REVISION));
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Revision revision(AccessPlan plan, UUID id, int revisionNo) {
        requireHead(plan, id);
        var predicate = scopedPredicate(access, plan, REVISION);
        var row = mapper.version(tenant(plan), id.toString(), revisionNo, predicate);
        if (row == null) throw denied();
        return contents(plan, id, row, predicate);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> approvals(AccessPlan plan, UUID id) {
        requireHead(plan, id);
        return mapper.approvals(tenant(plan), id.toString(), scopedPredicate(access, plan, REVISION));
    }

    private Map<String, Object> requireHead(AccessPlan plan, UUID id) {
        var row = mapper.head(tenant(plan), id.toString(), scopedPredicate(access, plan, HEAD));
        if (row == null) throw denied();
        return row;
    }

    private Revision selected(AccessPlan plan, UUID id, Object selected, Predicate predicate) {
        if (!(selected instanceof String revision)) return null;
        var row = mapper.revision(tenant(plan), id.toString(), revision, predicate);
        return row == null ? null : contents(plan, id, row, predicate);
    }

    private Revision contents(AccessPlan plan, UUID id, Map<String, Object> row, Predicate predicate) {
        String tenant = tenant(plan);
        String agreement = id.toString();
        String revision = (String) row.get("id");
        return new Revision(project(row, plan), mapper.lines(tenant, agreement, revision, predicate),
                mapper.settlements(tenant, agreement, revision, predicate).stream()
                        .map(item -> project(item, plan)).toList(),
                mapper.terms(tenant, agreement, revision, predicate));
    }

    /** 同一权威计划保护两个侧别及所有折算金额；敏感原文在 HTTP 序列化前移除，SQL DATE 按业务日输出 YYYY-MM-DD。 */
    private static Map<String, Object> project(Map<String, Object> row, AccessPlan plan) {
        var result = new LinkedHashMap<String, Object>(row.size());
        row.forEach((key, value) -> {
            if (value instanceof java.sql.Date sqlDate) {
                result.put(key, sqlDate.toLocalDate().toString());
            } else if (value instanceof java.time.LocalDate localDate) {
                result.put(key, localDate.toString());
            } else {
                result.put(key, value);
            }
        });
        if (hidden(plan, "contractAmount")) {
            AMOUNTS.forEach(result::remove);
        }
        if (hidden(plan, "commissionRate")) result.remove("commissionRate");
        if (hidden(plan, "commissionPartyId")) result.remove("commissionPartyId");
        return result;
    }

    private static boolean hidden(AccessPlan plan, String field) {
        return plan.fields().get(field) == FieldSecurity.Mode.HIDDEN;
    }

    /**
     * 公共 SQL 门禁同时验证谓词与其原始计划，确保 SQL 执行所用的操作和租户与授权一致。
     * @param access 公共规则编译器
     * @param plan 本次操作取得的权威计划
     * @param mapping 业务固定列映射
     * @return 与计划关联的参数化行范围
     */
    static Predicate scopedPredicate(RowAccessControl access, AccessPlan plan, Mapping mapping) {
        Predicate predicate = access.predicate(plan, mapping);
        return new Predicate(predicate.sql(), predicate.parameters(), plan);
    }

    private static Mapping mapping(String ownership) {
        return new Mapping(RESOURCE, new Column("a.id", UUID), new Column(ownership + ".department_id", UUID),
                Map.of("companyId", new Column(ownership + ".company_id", UUID),
                        "departmentId", new Column(ownership + ".department_id", UUID),
                        "staffId", new Column(ownership + ".staff_id", UUID),
                        "agreementType", new Column("a.agreement_type", TEXT),
                        "createdBy", new Column("a.created_by", UUID)));
    }

    private static String tenant(AccessPlan plan) {
        return plan.subject().tenantId().toString();
    }

    private static Rejection denied() {
        return new Rejection(403, "AGREEMENT_ACCESS_DENIED");
    }
}
