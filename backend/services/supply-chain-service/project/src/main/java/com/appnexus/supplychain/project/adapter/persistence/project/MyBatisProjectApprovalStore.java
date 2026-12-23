package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime.ApprovalRecord;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.supplychain.project.application.project.ProjectApprovalStore;
import com.appnexus.supplychain.project.application.project.ProjectBusinessClock;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务项目审批存储适配器：冻结记录读取与幂等终态回写。
 */
public class MyBatisProjectApprovalStore implements ProjectApprovalStore {
    private final ProjectApprovalMapper mapper;

    /** @param mapper 审批 SQL 映射 */
    public MyBatisProjectApprovalStore(ProjectApprovalMapper mapper) {
        this.mapper = mapper;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public ApprovalRecord approval(String tenant, String id, boolean lock) {
        Map<String, Object> row = mapper.approval(tenant, id, lock);
        if (row == null) {
            throw new Rejection(404, "PROJECT_NOT_FOUND");
        }
        return record(row);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void complete(String tenant, String id, String actor, long basisVersion, String deliveryId,
                         String instanceId, String result, ProjectBusinessClock clock) {
        Map<String, Object> row = mapper.approval(tenant, id, true);
        if (row == null) {
            throw stateConflict();
        }
        // 同一轮次终态重复投递保持幂等成功，不重复推进版本或修订。
        if (deliveryId != null && deliveryId.equals(row.get("approvalDeliveryId"))
                && Objects.equals(instanceId, row.get("approvalInstanceId"))
                && Objects.equals(actor, row.get("approvalApplicantId"))
                && result.equals(row.get("approvalState"))) {
            return;
        }
        if (!"SUBMITTED".equals(row.get("approvalState"))
                || row.get("approvalDeliveryId") != null
                || !Objects.equals(instanceId, row.get("approvalInstanceId"))
                || !Objects.equals(actor, row.get("approvalApplicantId"))) {
            throw stateConflict();
        }
        TradeProject head = ProjectRows.state(row);
        TradeProject.Action purpose = head.pendingAction();
        TradeProject.ApprovalState outcome = TradeProject.ApprovalState.valueOf(result);
        boolean approved = outcome == TradeProject.ApprovalState.APPROVED;
        LocalDate today = clock.today(UUID.fromString(tenant), ProjectRows.instant(row.get("databaseNow")));
        TradeProject next;
        try {
            next = head.completeApproval(basisVersion, outcome, today, ProjectRows.date(row.get("expiryDate")));
        } catch (TradeProject.Conflict ex) {
            throw new Rejection(409, ex.code());
        }
        String working = text(head.workingRevisionId());
        String current = text(head.currentRevisionId());
        if (purpose != TradeProject.Action.TERMINATION) {
            if (approved) {
                if (purpose == TradeProject.Action.CHANGE && mapper.supersede(tenant, id, actor, current) != 1) {
                    throw stateConflict();
                }
                if (mapper.effectRevision(tenant, id, actor, working, next.revisionNo()) != 1) {
                    throw stateConflict();
                }
            } else if (mapper.rejectRevision(tenant, id, actor, working) != 1) {
                throw stateConflict();
            }
        }
        int effective = approved && purpose != TradeProject.Action.TERMINATION ? 1 : 0;
        if (mapper.finishHead(tenant, id, actor, basisVersion, instanceId, deliveryId, result,
                next.status().name(), next.pendingAction().name(),
                text(next.currentRevisionId()), text(next.workingRevisionId()), next.revisionNo(), effective,
                (String) row.get("revisionCompanyId"), (String) row.get("revisionDepartmentId"),
                (String) row.get("revisionStaffId"), (String) row.get("revisionTradeType"),
                next.terminationDate(), next.terminationReason()) != 1) {
            throw stateConflict();
        }
        if (mapper.finishApproval(tenant, id, actor, head.approvalRound(), instanceId, result, deliveryId) != 1) {
            throw stateConflict();
        }
    }

    private static ApprovalRecord record(Map<String, Object> row) {
        Map<String, Object> values = new LinkedHashMap<>();
        put(values, "projectNo", row.get("projectNo"));
        put(values, "projectKind", row.get("projectKind"));
        put(values, "tradeType", row.get("revisionTradeType") != null ? row.get("revisionTradeType") : row.get("tradeType"));
        put(values, "currency", row.get("currency"));
        put(values, "effectiveDate", text(row.get("effectiveDate")));
        put(values, "expiryDate", text(row.get("expiryDate")));
        put(values, "purchaseAmount", row.get("purchaseAmount"));
        put(values, "salesAmount", row.get("salesAmount"));
        put(values, "revisionNo", ((Number) row.get("revisionNo")).intValue() + 1);
        put(values, "changeReason", row.get("changeReason"));
        put(values, "terminationDate", text(row.get("terminationDate")));
        put(values, "terminationReason", row.get("terminationReason"));
        long recordVersion = !"SUBMITTED".equals(row.get("approvalState"))
                && row.get("approvalDeliveryId") != null
                && row.get("approvalBasisVersion") instanceof Number basis
                ? basis.longValue()
                : ((Number) row.get("version")).longValue();
        return new ApprovalRecord(
                recordVersion,
                (String) row.get("revisionDepartmentId"),
                (String) row.get("approvalState"),
                (String) row.get("approvalApplicantId"),
                (String) row.get("approvalInstanceId"),
                (String) row.get("approvalDeliveryId"),
                values);
    }

    private static void put(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static Rejection stateConflict() {
        return new Rejection(409, "PROJECT_STATE_CONFLICT");
    }
}
