package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementReferenceChecks;
import java.util.List;

/**
 * 通过主数据已有授权批量端口校验协议引用。源对象权限不足、停用或角色不符时，
 * 主数据不返回该键，本适配器据此拒绝，不逐条查询也不暴露具体原因。
 */
public final class MasterDataAgreementReferenceAdapter implements AgreementReferenceChecks {
    private final MasterDataReferenceNames source;

    /** @param source 主数据授权批量端口，源表继续由主数据拥有 */
    public MasterDataAgreementReferenceAdapter(MasterDataReferenceNames source) {
        this.source = source;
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
}
