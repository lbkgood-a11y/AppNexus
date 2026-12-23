package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectBusinessClock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** 按租户参数 {@code business.time-zone} 计算业务项目当日业务日期。 */
public final class TenantParameterProjectTimeZoneAdapter implements ProjectBusinessClock {
    static final String BUSINESS_TIME_ZONE = "business.time-zone";
    private final TenantParameters parameters;

    /** @param parameters 租户非敏感参数公开端口 */
    public TenantParameterProjectTimeZoneAdapter(TenantParameters parameters) {
        this.parameters = parameters;
    }

    /** {@inheritDoc} */
    @Override
    public LocalDate today(UUID tenantId, Instant databaseUtcNow) {
        if (databaseUtcNow == null) {
            throw new ProjectRejection(409, "PROJECT_STATE_CONFLICT");
        }
        String zone = parameters.value(tenantId, BUSINESS_TIME_ZONE);
        try {
            return LocalDate.ofInstant(databaseUtcNow, ZoneId.of(zone));
        } catch (DateTimeException ex) {
            throw new ProjectRejection(400, "PROJECT_INVALID", BUSINESS_TIME_ZONE, "租户业务时区配置无效");
        }
    }
}
