package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.application.agreement.AgreementCurrencySettings;

/** 从租户参数读取协议报告币配置；未配置的报告币不参与折算，也不写入修订。 */
public final class TenantParameterCurrencyAdapter implements AgreementCurrencySettings {
    private static final String REPORT1 = "accounting.report-currency-1";
    private static final String REPORT2 = "accounting.report-currency-2";
    private final TenantParameters parameters;

    /** @param parameters 租户非敏感参数公开端口 */
    public TenantParameterCurrencyAdapter(TenantParameters parameters) {
        this.parameters = parameters;
    }

    /** {@inheritDoc} */
    @Override
    public ReportCurrencies reportCurrencies(VerifiedTenantContext context) {
        String report1 = null;
        String report2 = null;
        for (var parameter : parameters.list(context)) {
            if (REPORT1.equals(parameter.key()) && !parameter.value().isBlank()) {
                report1 = parameter.value();
            }
            if (REPORT2.equals(parameter.key()) && !parameter.value().isBlank()) {
                report2 = parameter.value();
            }
        }
        return new ReportCurrencies(report1, report2);
    }
}
