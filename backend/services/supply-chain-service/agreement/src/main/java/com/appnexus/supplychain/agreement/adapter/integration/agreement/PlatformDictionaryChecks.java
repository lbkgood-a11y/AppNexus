package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDictionaryChecks;
import java.util.Collection;
import java.util.HashSet;

/**
 * 按平台字典公开端口校验协议保存的字典业务值。协议只保存字典项业务值，
 * 提交审批时复核该值仍属于对应字典的启用项；停用或删除的值不能进入审批。
 */
public final class PlatformDictionaryChecks implements AgreementDictionaryChecks {
    private final DictionaryManagement dictionaries;

    /** @param dictionaries 平台字典公开端口 */
    public PlatformDictionaryChecks(DictionaryManagement dictionaries) {
        this.dictionaries = dictionaries;
    }

    /** {@inheritDoc} */
    @Override
    public void requireEnabled(VerifiedTenantContext context, String dictionaryCode, Collection<String> values) {
        if (values.isEmpty()) {
            return;
        }
        var identity = new DictionaryManagement.Context(context.accountId(), context.tenantId(), context.memberId());
        var enabled = new HashSet<String>();
        for (var item : dictionaries.enabledItems(identity, dictionaryCode)) {
            enabled.add(item.value());
        }
        for (var value : values) {
            if (!enabled.contains(value)) {
                throw new AgreementRejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE", dictionaryCode,
                        "字典值不可用或已停用");
            }
        }
    }
}
