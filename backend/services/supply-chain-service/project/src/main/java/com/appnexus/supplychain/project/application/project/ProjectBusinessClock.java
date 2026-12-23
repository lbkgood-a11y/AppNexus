package com.appnexus.supplychain.project.application.project;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** 租户业务时钟端口，根据租户业务时区将数据库 UTC 时间转换为业务当日。 */
public interface ProjectBusinessClock {
    /**
     * @param tenantId 目标租户 UUID
     * @param databaseUtcNow 数据库 UTC 时间戳
     * @return 租户业务当日
     */
    LocalDate today(UUID tenantId, Instant databaseUtcNow);
}
