package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.AgreementDraft;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftWriter;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

/**
 * 协议草稿写入适配器。锁定、范围核对、校验、金额落库和版本推进都在同一事务内完成；
 * 唯一约束冲突和范围外目标归属都会使整笔写入回滚。
 */
public class MyBatisAgreementDraftWriter implements AgreementDraftWriter {
    private final AgreementDraftWriteMapper mapper;
    private final RowAccessControl access;
    private final ScopedWriteGate gate;

    /** @param mapper 草稿写语句 @param access 统一行范围编译 @param gate 事务范围写入许可 */
    public MyBatisAgreementDraftWriter(AgreementDraftWriteMapper mapper, RowAccessControl access,
                                       ScopedWriteGate gate) {
        this.mapper = mapper;
        this.access = access;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public UUID create(AccessPlan plan, AgreementDraft draft, Preparation prepare) {
        String tenant = plan.subject().tenantId().toString();
        String actor = plan.subject().accountId().toString();
        UUID id = UUID.randomUUID();
        UUID revision = UUID.randomUUID();
        gate.authorize(plan, id);
        var prepared = prepare.prepare(new LockedDraft(null, null, Agreement.draft(revision), null));
        try {
            mapper.insertHead(tenant, id.toString(), actor, prepared);
            mapper.insertRevision(tenant, id.toString(), revision.toString(), actor, prepared);
            mapper.linkWorking(tenant, id.toString(), revision.toString());
            writeChildren(tenant, id.toString(), revision.toString(), actor, prepared);
        } catch (DuplicateKeyException duplicated) {
            throw new Rejection(409, "AGREEMENT_NO_DUPLICATED");
        }
        // 新建后的目标归属必须落在本次计划范围内；范围外目标整笔回滚，不留下越权记录。
        if (mapper.verifyScope(tenant, id.toString(),
                MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD)) == null) {
            throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        }
        return id;
    }

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void replace(AccessPlan plan, UUID id, long version, AgreementDraft draft, Preparation prepare) {
        String tenant = plan.subject().tenantId().toString();
        String actor = plan.subject().accountId().toString();
        String agreement = id.toString();
        var row = mapper.lock(tenant, agreement,
                MyBatisAgreementQueries.scopedPredicate(access, plan, MyBatisAgreementQueries.HEAD));
        if (row == null) {
            throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        }
        var head = AgreementRows.state(row);
        try {
            head.save(version);
        } catch (Agreement.Conflict conflict) {
            throw new Rejection(409, conflict.code());
        }
        // 锁定工作修订原值属于本次保存的一部分，必须先取得同一记录的写入许可。
        gate.authorize(plan, id);
        String revision = head.workingRevisionId().toString();
        var current = mapper.lockRevision(tenant, agreement, revision);
        if (current == null || !"DRAFT".equals(current.get("revisionStatus"))) {
            throw new Rejection(409, "AGREEMENT_STATE_CONFLICT");
        }
        var prepared = prepare.prepare(new LockedDraft((String) row.get("agreementNo"),
                AgreementRevision.Type.valueOf((String) row.get("agreementType")), head, current));
        var reusableKeys = reusableLineKeys(mapper.existingLineKeys(tenant, agreement, revision), prepared);
        try {
            mapper.deleteTerms(tenant, agreement, revision);
            mapper.deleteSettlements(tenant, agreement, revision);
            mapper.deleteLines(tenant, agreement, revision);
            if (mapper.updateRevision(tenant, agreement, revision, actor, prepared) != 1
                    || mapper.updateHead(tenant, agreement, version, actor, prepared) != 1) {
                throw new Rejection(409, "AGREEMENT_VERSION_CONFLICT");
            }
            writeChildren(tenant, agreement, revision, actor, prepared, reusableKeys);
        } catch (DuplicateKeyException duplicated) {
            throw new Rejection(409, "AGREEMENT_INVALID");
        }
    }

    private void writeChildren(String tenant, String agreement, String revision, String actor,
                               PreparedRevision prepared) {
        writeChildren(tenant, agreement, revision, actor, prepared, new java.util.LinkedHashMap<>());
    }

    private void writeChildren(String tenant, String agreement, String revision, String actor,
                               PreparedRevision prepared, Map<String, String> reusableKeys) {
        int order = 0;
        for (var line : prepared.lines()) {
            // 新明细由服务端生成跨修订稳定标识；已有明细优先沿用客户端提交的原标识，未提交时按同商品与有效客户复用本工作修订原标识。
            String naturalKey = lineIdentity(line.productId(), line.customerId());
            String lineKey = line.lineKey() != null ? line.lineKey()
                    : reusableKeys.containsKey(naturalKey) ? reusableKeys.remove(naturalKey)
                    : UUID.randomUUID().toString();
            mapper.insertLine(tenant, agreement, revision, UUID.randomUUID().toString(), order++, actor,
                    new PreparedRevision.Line(lineKey, line.productId(), line.unitId(), line.quantity(),
                            line.customerId(), line.inheritsCustomer(), line.purchaseUnitPrice(),
                            line.purchaseTaxRate(), line.purchase(), line.salesUnitPrice(), line.salesTaxRate(),
                            line.sales(), line.remark()));
        }
        order = 0;
        for (var settlement : prepared.settlements()) {
            mapper.insertSettlement(tenant, agreement, revision, UUID.randomUUID().toString(), order++, actor,
                    settlement);
        }
        order = 0;
        for (var term : prepared.terms()) {
            mapper.insertTerm(tenant, agreement, revision, UUID.randomUUID().toString(), order++, actor, term);
        }
    }

    private static Map<String, String> reusableLineKeys(java.util.List<Map<String, Object>> existing,
                                                        PreparedRevision prepared) {
        var claimed = new java.util.HashSet<String>();
        for (var line : prepared.lines()) {
            if (line.lineKey() != null) {
                claimed.add(line.lineKey());
            }
        }
        var reusable = new java.util.LinkedHashMap<String, String>();
        for (var row : existing) {
            if (row.get("lineKey") instanceof String key && !claimed.contains(key)
                    && row.get("productId") instanceof String product) {
                reusable.putIfAbsent(lineIdentity(product, (String) row.get("customerId")), key);
            }
        }
        return reusable;
    }

    private static String lineIdentity(String productId, String customerId) {
        return productId + ":" + java.util.Objects.toString(customerId, "");
    }
}
