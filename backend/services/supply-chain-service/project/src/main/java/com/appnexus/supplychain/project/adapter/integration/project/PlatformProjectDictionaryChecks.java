package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectDictionaryChecks;
import java.util.HashSet;
import java.util.Set;

/** 通过平台字典公开端口校验业务项目引用的字典项（如 {@code supply_trade_type}）是否启用。 */
public final class PlatformProjectDictionaryChecks implements ProjectDictionaryChecks {
    private final DictionaryManagement dictionaries;

    /** @param dictionaries 平台字典管理公开端口 */
    public PlatformProjectDictionaryChecks(DictionaryManagement dictionaries) {
        this.dictionaries = dictionaries;
    }

    /** {@inheritDoc} */
    @Override
    public void requireEnabled(VerifiedTenantContext context, String dictionaryCode, String value, String field) {
        if (value == null || value.isBlank()) {
            return;
        }
        var identity = new DictionaryManagement.Context(context.accountId(), context.tenantId(), context.memberId());
        Set<String> enabled = new HashSet<>();
        for (var item : dictionaries.enabledItems(identity, dictionaryCode)) {
            enabled.add(item.value());
        }
        if (!enabled.contains(value)) {
            throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", field, "字典值不可用或已停用");
        }
    }
}
