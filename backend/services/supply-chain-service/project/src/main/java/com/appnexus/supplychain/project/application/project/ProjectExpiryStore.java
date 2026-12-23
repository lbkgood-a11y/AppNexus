package com.appnexus.supplychain.project.application.project;

import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** 项目到期自动扫描输出端口。 */
public interface ProjectExpiryStore {
    /** 单批最大扫描条数。 */
    int BATCH_SIZE = 200;

    /** 候选租户及数据库当前 UTC 时间。 */
    record TenantTarget(UUID tenantId, Instant databaseNow) {
    }

    /** 已锁定的到期候选项目。 */
    record Candidate(UUID id, TradeProject project, LocalDate expiryDate) {
    }

    /** @param authorize 定时操作资格校验回调 @return 存在待扫描项目的候选租户 */
    List<TenantTarget> candidateTenants(Runnable authorize);

    /**
     * 在单租户短事务内锁定并推进一批到期项目。
     *
     * @param tenantId 目标租户
     * @param today 租户业务时区当日
     * @param limit 本批最大条数（1–200）
     * @param authorize 定时操作资格校验回调
     * @param transition 领域状态转换
     * @return 实际更新条数
     */
    int expireBatch(UUID tenantId, LocalDate today, int limit, Runnable authorize,
                    Function<Candidate, TradeProject> transition);
}
