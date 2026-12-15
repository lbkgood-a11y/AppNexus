package com.appnexus.supplychain.agreement.application.agreement;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 协议业务日期端口。业务当日由数据库 UTC 当前时间按租户业务时区换算，
 * 不使用应用服务器时钟，也不使用展示时区；到期、续期、终止和可引用日期共用同一规则。
 */
public interface AgreementBusinessClock {
    /**
     * @param tenantId 可信租户 UUID
     * @param databaseNow 同一事务内由数据库返回的 UTC 当前时间
     * @return 租户业务时区下的业务当日
     */
    LocalDate today(UUID tenantId, Instant databaseNow);
}
