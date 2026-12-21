package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime.ApprovalRecord;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementApprovalStore;
import com.appnexus.supplychain.agreement.application.agreement.AgreementBusinessClock;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

/**
 * 协议审批记录适配器。冻结记录按可信租户和协议标识读取；
 * 终态回写先在行锁下复核依据，再按用途封存或生效修订，最后一次性签发协议头和审批轮次。
 */
public class MyBatisAgreementApprovalStore implements AgreementApprovalStore {
    private final AgreementApprovalMapper mapper;

    /** @param mapper 审批固定语句 */
    public MyBatisAgreementApprovalStore(AgreementApprovalMapper mapper) {
        this.mapper = mapper;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public ApprovalRecord approval(String tenant, String id, boolean lock) {
        var row = mapper.approval(tenant, id, lock);
        if (row == null) {
            throw new Rejection(404, "AGREEMENT_NOT_FOUND");
        }
        return record(row);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void complete(String tenant, String id, String actor, long basisVersion, String deliveryId,
                         String instanceId, String result, AgreementBusinessClock clock) {
        var row = mapper.approval(tenant, id, true);
        if (row == null) {
            throw stateConflict();
        }
        // 同一轮次终态重复投递保持幂等返回，不重复推进版本与修订；伪造或过期实例在修改任何修订前立即拒绝。
        if (deliveryId != null && deliveryId.equals(row.get("approvalDeliveryId"))
                && java.util.Objects.equals(instanceId, row.get("approvalInstanceId"))
                && java.util.Objects.equals(actor, row.get("approvalApplicantId"))
                && result.equals(row.get("approvalState"))) {
            return;
        }
        if (!"SUBMITTED".equals(row.get("approvalState"))
                || row.get("approvalDeliveryId") != null
                || !java.util.Objects.equals(instanceId, row.get("approvalInstanceId"))
                || !java.util.Objects.equals(actor, row.get("approvalApplicantId"))) {
            throw stateConflict();
        }
        var head = AgreementRows.state(row);
        Agreement.Action purpose = head.pendingAction();
        Agreement.ApprovalState outcome = Agreement.ApprovalState.valueOf(result);
        boolean approved = outcome == Agreement.ApprovalState.APPROVED;
        LocalDate today = clock.today(UUID.fromString(tenant), AgreementRows.instant(row.get("databaseNow")));
        Agreement next;
        try {
            next = head.completeApproval(basisVersion, outcome, today, AgreementRows.date(row.get("expiryDate")));
        } catch (Agreement.Conflict conflict) {
            throw new Rejection(409, conflict.code());
        }
        String working = text(head.workingRevisionId());
        String current = text(head.currentRevisionId());
        if (purpose != Agreement.Action.TERMINATION) {
            if (approved) {
                // 变更通过时先封存旧修订，再生效新修订，避免两份修订同时处于生效状态。
                if (purpose == Agreement.Action.CHANGE && mapper.supersede(tenant, id, actor, current) != 1) {
                    throw stateConflict();
                }
                if (mapper.effectRevision(tenant, id, actor, working, next.revisionNo()) != 1) {
                    throw stateConflict();
                }
            } else if (mapper.rejectRevision(tenant, id, actor, working) != 1) {
                throw stateConflict();
            }
        }
        int effective = approved && purpose != Agreement.Action.TERMINATION ? 1 : 0;
        if (mapper.finishHead(tenant, id, actor, basisVersion, instanceId, deliveryId, result, purpose.name(),
                next.status().name(), next.pendingAction().name(), text(next.currentRevisionId()),
                text(next.workingRevisionId()), next.revisionNo(), effective,
                (String) row.get("revisionCompanyId"), (String) row.get("revisionDepartmentId"),
                (String) row.get("revisionStaffId"), next.terminationDate(), next.terminationReason()) != 1) {
            throw stateConflict();
        }
        if (mapper.finishApproval(tenant, id, actor, head.approvalRound(), instanceId, result, deliveryId) != 1) {
            throw stateConflict();
        }
    }

    /**
     * 冻结记录的公共关联。契约字段取自协议头和治理修订，金额取本类型适用侧的原币含税汇总；
     * 空值不进入映射，由公共桥接按契约投影并校验必填。
     */
    private static ApprovalRecord record(Map<String, Object> row) {
        Map<String, Object> values = new LinkedHashMap<>();
        put(values, "agreementNo", row.get("agreementNo"));
        put(values, "agreementType", row.get("agreementType"));
        put(values, "currency", row.get("currency"));
        put(values, "effectiveDate", text(row.get("effectiveDate")));
        put(values, "expiryDate", text(row.get("expiryDate")));
        put(values, "contractAmount", "PURCHASE".equals(row.get("agreementType"))
                ? row.get("purchaseAmount") : row.get("salesAmount"));
        put(values, "revisionNo", ((Number) row.get("revisionNo")).intValue() + 1);
        put(values, "changeReason", row.get("changeReason"));
        put(values, "terminationDate", text(row.get("terminationDate")));
        put(values, "terminationReason", row.get("terminationReason"));
        // 已完成终态交付的轮次保留该轮冻结依据版本供工作流终态幂等重放核对；提交态使用协议头实时版本。
        long recordVersion = !"SUBMITTED".equals(row.get("approvalState"))
                && row.get("approvalDeliveryId") != null
                && row.get("approvalBasisVersion") instanceof Number basis
                ? basis.longValue()
                : ((Number) row.get("version")).longValue();
        return new ApprovalRecord(recordVersion, (String) row.get("departmentId"),
                (String) row.get("approvalApplicantId"), (String) row.get("approvalState"),
                (String) row.get("approvalInstanceId"), (String) row.get("approvalDeliveryId"), values);
    }

    private static void put(Map<String, Object> values, String key, Object value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String text(UUID value) {
        return value == null ? null : value.toString();
    }

    private static Rejection stateConflict() {
        return new Rejection(409, "AGREEMENT_STATE_CONFLICT");
    }
}
