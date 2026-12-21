package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ProductUnitCheck;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementReferenceChecks;
import java.util.List;
import java.util.UUID;

/**
 * 通过主数据已有授权批量端口校验协议引用。源对象权限不足、停用或角色不符时，
 * 主数据不返回该键，本适配器据此拒绝，不逐条查询也不暴露具体原因。
 */
public final class MasterDataAgreementReferenceAdapter implements AgreementReferenceChecks {
    private final MasterDataReferenceNames source;
    private final AccountingGroupReferences accountingGroups;

    /** @param source 主数据授权批量端口，源表继续由主数据拥有 */
    public MasterDataAgreementReferenceAdapter(MasterDataReferenceNames source) {
        this(source, null);
    }

    /**
     * @param source 主数据授权批量端口，源表继续由主数据拥有
     * @param accountingGroups 核算组公开引用端口，可空
     */
    public MasterDataAgreementReferenceAdapter(MasterDataReferenceNames source,
                                               AccountingGroupReferences accountingGroups) {
        this.source = source;
        this.accountingGroups = accountingGroups;
    }

    /** {@inheritDoc} */
    @Override
    public void requireAvailable(VerifiedTenantContext context, List<Key> keys) {
        var resolved = ReferenceNames.resolveKeys(source, context, keys);
        for (var key : keys) {
            if (resolved.get(key) == null) {
                throw new AgreementRejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE", key.type(),
                        "引用的主数据不可用或不在当前授权范围内");
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public void requireCompatibleUnits(VerifiedTenantContext context, List<ProductUnit> units) {
        if (units == null || units.isEmpty()) {
            return;
        }
        var checks = units.stream().map(u -> new ProductUnitCheck(u.productId(), u.unitId())).toList();
        var incompatible = source.incompatibleProductUnits(context, checks);
        if (!incompatible.isEmpty()) {
            throw new AgreementRejection(400, "AGREEMENT_UNIT_INCOMPATIBLE", "lines",
                    "明细计量单位与商品不兼容或已停用");
        }
    }

    /** {@inheritDoc} */
    @Override
    public void requireSelectableAccountingGroup(VerifiedTenantContext context,
                                                 UUID accountingGroupId,
                                                 UUID departmentId) {
        if (accountingGroupId == null || accountingGroups == null) {
            return;
        }
        try {
            accountingGroups.requireSelectable(context, List.of(accountingGroupId.toString()),
                    departmentId == null ? null : departmentId.toString());
        } catch (Rejection rejected) {
            throw new AgreementRejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE", "accountingGroupId",
                    "所选核算组不可用或未关联当前业务部门");
        }
    }
}
