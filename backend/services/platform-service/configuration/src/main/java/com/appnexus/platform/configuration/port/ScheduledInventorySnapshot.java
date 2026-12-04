package com.appnexus.platform.configuration.port;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

/** 库存快照调度的跨模块输出端口，由组合应用连接仓储公开用例。 */
public interface ScheduledInventorySnapshot {
    /** 配置时复核当前租户账号是否有指定仓库的有效读取权限。 */
    void validate(VerifiedTenantContext context, UUID warehouse);

    /** @return 关联仓储快照的 UUID；目标事务失败时抛出拒绝或执行异常 */
    UUID capture(UUID tenant, UUID delegatedAccount, UUID warehouse, Instant triggerAt, ZoneId zone,
                 VerifiedTenantContext manualContext);
}
