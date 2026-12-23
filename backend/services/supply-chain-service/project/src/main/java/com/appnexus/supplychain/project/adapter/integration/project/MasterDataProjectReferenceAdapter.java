package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ProductUnitCheck;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectReferenceChecks;
import java.util.List;
import java.util.UUID;

/** 通过主数据与核算组公开授权端口校验业务项目引用。 */
public final class MasterDataProjectReferenceAdapter implements ProjectReferenceChecks {
    private final MasterDataReferenceNames source;
    private final AccountingGroupReferences accountingGroups;

    /**
     * @param source 主数据授权批量端口
     * @param accountingGroups 核算组公开引用端口，可空
     */
    public MasterDataProjectReferenceAdapter(MasterDataReferenceNames source,
                                             AccountingGroupReferences accountingGroups) {
        this.source = source;
        this.accountingGroups = accountingGroups;
    }

    /** {@inheritDoc} */
    @Override
    public void requireAvailable(VerifiedTenantContext context, List<Key> keys) {
        var resolved = ReferenceNames.resolveKeys(source, context, keys);
        for (Key key : keys) {
            if (resolved.get(key) == null) {
                throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", key.type(),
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
        if (!source.incompatibleProductUnits(context, checks).isEmpty()) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "lines", "明细计量单位与商品不兼容或已停用");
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
            throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", "accountingGroupId",
                    "所选核算组不可用或未关联当前业务部门");
        }
    }
}
