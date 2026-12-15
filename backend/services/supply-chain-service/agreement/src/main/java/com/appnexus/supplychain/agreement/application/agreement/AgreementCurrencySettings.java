package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;

/** 协议折算所需的租户币种设置端口。 */
public interface AgreementCurrencySettings {
    /**
     * 当前租户已配置的报告币。
     *
     * @param context 可信租户成员
     * @return 第一、第二报告币 ISO 4217；未配置时对应项为空
     */
    ReportCurrencies reportCurrencies(VerifiedTenantContext context);

    /**
     * 租户报告币配置。
     *
     * @param report1 第一报告币 ISO 4217，未配置为空
     * @param report2 第二报告币 ISO 4217，未配置为空
     */
    record ReportCurrencies(String report1, String report2) {}
}
