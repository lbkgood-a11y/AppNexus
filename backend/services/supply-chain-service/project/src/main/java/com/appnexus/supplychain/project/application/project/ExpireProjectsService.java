package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.supplychain.project.api.project.ExpireProjectsUseCase;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 业务项目自动到期定时用例实现。逐租户分批推进已过失效日的生效项目，
 * 每次执行通过 {@link ScheduledOperations#require} 核验声明的操作资格，单租户异常不阻塞其余租户。
 */
public final class ExpireProjectsService implements ExpireProjectsUseCase {
    private final ProjectExpiryStore store;
    private final ProjectBusinessClock clock;
    private final ScheduledOperations operations;

    /**
     * @param store 到期扫描持久化端口
     * @param clock 租户业务时钟
     * @param operations 平台定时操作核验门禁
     */
    public ExpireProjectsService(ProjectExpiryStore store, ProjectBusinessClock clock,
                                 ScheduledOperations operations) {
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
        this.operations = Objects.requireNonNull(operations);
    }

    /** {@inheritDoc} */
    @Override
    public int expireDueProjects() {
        Runnable authorize = () -> operations.require(OPERATION, AUTHORITY);
        authorize.run();
        int total = 0;
        for (ProjectExpiryStore.TenantTarget target : store.candidateTenants(authorize)) {
            LocalDate today = clock.today(target.tenantId(), target.databaseNow());
            int updated;
            do {
                updated = store.expireBatch(target.tenantId(), today, ProjectExpiryStore.BATCH_SIZE, authorize,
                        candidate -> candidate.project().expire(today, candidate.expiryDate()));
                total += updated;
            } while (updated >= ProjectExpiryStore.BATCH_SIZE);
        }
        return total;
    }
}
