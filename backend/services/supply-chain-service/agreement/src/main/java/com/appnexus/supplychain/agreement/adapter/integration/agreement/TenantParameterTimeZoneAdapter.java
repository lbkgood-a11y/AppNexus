package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementBusinessClock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * 按租户参数 {@code business.time-zone} 计算协议业务当日。
 * 该参数独立于展示时区；未配置时取参数定义的默认值，配置值非法时拒绝办理，不静默回退。
 */
public final class TenantParameterTimeZoneAdapter implements AgreementBusinessClock {
    /** 租户业务时区参数编码，IANA 时区标识。 */
    static final String BUSINESS_TIME_ZONE = "business.time-zone";

    private final TenantParameters parameters;

    /** @param parameters 租户非敏感参数公开端口 */
    public TenantParameterTimeZoneAdapter(TenantParameters parameters) {
        this.parameters = parameters;
    }

    /** {@inheritDoc} */
    @Override
    public LocalDate today(UUID tenantId, Instant databaseNow) {
        if (databaseNow == null) {
            throw new AgreementRejection(409, "AGREEMENT_STATE_CONFLICT");
        }
        String zone = parameters.value(tenantId, BUSINESS_TIME_ZONE);
        try {
            return LocalDate.ofInstant(databaseNow, ZoneId.of(zone));
        } catch (DateTimeException invalid) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", BUSINESS_TIME_ZONE, "租户业务时区配置无效");
        }
    }
}
