package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.PreparedProjectRevision;
import com.appnexus.supplychain.project.application.project.PreparedProjectRevision.PreparedLine;
import com.appnexus.supplychain.project.application.project.ProjectDraftWriter;
import com.appnexus.supplychain.project.domain.project.ProjectElement;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务项目草稿写入适配器。严格遵循先 {@code gate.authorize(...)} 签发写入许可，
 * 再执行加锁校验与写表的事务顺序。
 */
public class MyBatisProjectDraftWriter implements ProjectDraftWriter {
    private static final int MAX_ANCESTOR_DEPTH = 32;

    private final ProjectDraftWriteMapper mapper;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;

    /**
     * @param mapper 草稿 SQL 映射
     * @param access 统一行范围编译器
     * @param gate 同事务范围写入许可门禁
     */
    public MyBatisProjectDraftWriter(ProjectDraftWriteMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        this.mapper = mapper;
        this.access = access;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public UUID create(AccessPlan plan, Supplier<PreparedProjectRevision> prepare) {
        UUID projectId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        String tenant = plan.subject().tenantId().toString();
        String actor = plan.subject().accountId().toString();
        gate.authorize(plan, projectId);
        // 组织本币、主数据与字典授权读取需在当前写事务内执行，避免 SCOPED_WRITE_PLAN_REQUIRED (TRANSACTION_REQUIRED)。
        PreparedProjectRevision draft = prepare.get();
        verifyParentExists(plan.subject().tenantId(), draft.parentProjectId());
        try {
            mapper.insertHead(tenant, projectId.toString(), actor,
                    draft.projectKind().name(),
                    draft.companyId().toString(), draft.departmentId().toString(), draft.staffId().toString(), draft);
            mapper.insertRevision(tenant, projectId.toString(), revisionId.toString(), actor,
                    str(draft.parentProjectId()), mode(draft), ProjectElement.format(draft.businessElements()),
                    draft.companyId().toString(), draft.departmentId().toString(), draft.staffId().toString(),
                    str(draft.accountingGroupId()), str(draft.customerId()), str(draft.supplierId()),
                    str(draft.trusterId()), draft);
            mapper.linkWorking(tenant, projectId.toString(), revisionId.toString());
            insertLines(tenant, projectId.toString(), revisionId.toString(), actor, draft);
        } catch (DuplicateKeyException ex) {
            throw new ProjectRejection(409, "PROJECT_NO_DUPLICATED", "projectNo", "项目编号已存在");
        }
        return projectId;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void update(AccessPlan plan, UUID id, long version, Supplier<PreparedProjectRevision> prepare) {
        String tenant = plan.subject().tenantId().toString();
        String actor = plan.subject().accountId().toString();
        Map<String, Object> row = mapper.lockForUpdate(tenant, id.toString(),
                MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD));
        if (row == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        TradeProject head = ProjectRows.state(row);
        try {
            head.assertEditable(version);
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        }
        gate.authorize(plan, id);
        PreparedProjectRevision draft = prepare.get();
        verifyParentExists(plan.subject().tenantId(), draft.parentProjectId());
        if (draft.parentProjectId() != null) {
            var ancestors = ancestorChain(plan.subject().tenantId(), draft.parentProjectId());
            if (TradeProjectAmountRules.formsParentCycle(id, draft.parentProjectId(), ancestors)) {
                throw new ProjectRejection(400, "PROJECT_PARENT_CYCLE", "parentProjectId",
                        "父项目不能为自身或造成循环引用");
            }
        }
        String revision = head.workingRevisionId().toString();
        if (mapper.updateRevision(tenant, id.toString(), revision, actor,
                str(draft.parentProjectId()), mode(draft), ProjectElement.format(draft.businessElements()),
                draft.companyId().toString(), draft.departmentId().toString(), draft.staffId().toString(),
                str(draft.accountingGroupId()), str(draft.customerId()), str(draft.supplierId()),
                str(draft.trusterId()), draft) != 1) {
            throw new Rejection(409, "PROJECT_STATE_CONFLICT");
        }
        mapper.deletePurLines(tenant, id.toString(), revision);
        mapper.deleteSaleLines(tenant, id.toString(), revision);
        insertLines(tenant, id.toString(), revision, actor, draft);
        if (mapper.updateHead(tenant, id.toString(), version, actor,
                draft.companyId().toString(), draft.departmentId().toString(), draft.staffId().toString(), draft) != 1) {
            throw new Rejection(409, "PROJECT_VERSION_CONFLICT");
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void delete(AccessPlan plan, UUID id, long version) {
        String tenant = plan.subject().tenantId().toString();
        Map<String, Object> row = mapper.lockForDelete(tenant, id.toString(),
                MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD));
        if (row == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        TradeProject head = ProjectRows.state(row);
        try {
            head.assertDeletable(version);
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        }
        gate.authorize(plan, id);
        String revision = head.workingRevisionId() == null ? null : head.workingRevisionId().toString();
        if (revision != null) {
            mapper.deleteDraftPurLines(tenant, id.toString(), revision);
            mapper.deleteDraftSaleLines(tenant, id.toString(), revision);
        }
        mapper.clearWorkingPointer(tenant, id.toString(), version);
        mapper.deleteDraftRevisions(tenant, id.toString());
        if (mapper.deleteHead(tenant, id.toString(), version) != 1) {
            throw new Rejection(409, "PROJECT_VERSION_CONFLICT");
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public int copyPurLines(AccessPlan plan, UUID id, long version, String saleCategory, boolean replaceExisting) {
        String tenant = plan.subject().tenantId().toString();
        String actor = plan.subject().accountId().toString();
        Map<String, Object> row = mapper.lockForUpdate(tenant, id.toString(),
                MyBatisProjectQueries.scopedPredicate(access, plan, MyBatisProjectQueries.HEAD));
        if (row == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        TradeProject head = ProjectRows.state(row);
        try {
            head.assertEditable(version);
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        }
        gate.authorize(plan, id);
        String revision = head.workingRevisionId().toString();
        if (replaceExisting) {
            mapper.deleteSaleLines(tenant, id.toString(), revision);
        }
        int baseSort = replaceExisting ? 0 : mapper.maxSaleSort(tenant, id.toString(), revision);
        int copied = mapper.copyPurToSaleLines(tenant, id.toString(), revision, baseSort, saleCategory, actor);
        mapper.recomputeSaleTotals(tenant, id.toString(), revision, actor);
        if (mapper.bumpVersion(tenant, id.toString(), version, actor) != 1) {
            throw new Rejection(409, "PROJECT_VERSION_CONFLICT");
        }
        return copied;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public List<UUID> ancestorChain(UUID tenantId, UUID parentId) {
        List<UUID> chain = new ArrayList<>();
        Set<UUID> visited = new HashSet<>();
        UUID cursor = parentId;
        String tenant = tenantId.toString();
        for (int depth = 0; cursor != null && depth < MAX_ANCESTOR_DEPTH; depth++) {
            if (!visited.add(cursor)) {
                break;
            }
            chain.add(cursor);
            String next = mapper.findParentProjectId(tenant, cursor.toString());
            cursor = next == null ? null : UUID.fromString(next);
        }
        return chain;
    }

    private void verifyParentExists(UUID tenantId, UUID parentId) {
        if (parentId == null) {
            return;
        }
        String status = mapper.findProjectStatus(tenantId.toString(), parentId.toString());
        if (status == null) {
            throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", "parentProjectId", "所选父项目不存在或不可用");
        }
    }

    private void insertLines(String tenant, String id, String revision, String actor, PreparedProjectRevision draft) {
        for (PreparedLine line : draft.purLines()) {
            mapper.insertPurLine(tenant, id, revision, UUID.randomUUID().toString(),
                    line.lineKey().toString(), line.detailCategory().name(), str(line.linkedLineKey()),
                    line.productId().toString(), line.contractUnitId().toString(), line.standardUnitId().toString(),
                    actor, line);
        }
        for (PreparedLine line : draft.saleLines()) {
            mapper.insertSaleLine(tenant, id, revision, UUID.randomUUID().toString(),
                    line.lineKey().toString(), line.detailCategory().name(), str(line.linkedLineKey()),
                    line.productId().toString(), line.contractUnitId().toString(), line.standardUnitId().toString(),
                    actor, line);
        }
    }

    private static String mode(PreparedProjectRevision draft) {
        return draft.projectMode() == null ? null : draft.projectMode().name();
    }

    private static String str(UUID value) {
        return value == null ? null : value.toString();
    }
}
