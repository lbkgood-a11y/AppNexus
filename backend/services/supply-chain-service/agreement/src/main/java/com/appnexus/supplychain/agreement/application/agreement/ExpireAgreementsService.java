package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * 协议自动到期用例实现。
 *
 * <p>每次扫描先通过平台 {@link ScheduledOperations} 复核唯一对象声明中的固定计划操作与系统准入键，
 * 再按租户业务时区计算当日，以每批不超过 200 条的独立短事务执行领域 {@link Agreement#expire} 状态迁移。
 * 单租户失败仅记录租户标识和异常类型并继续处理其余租户，不造成跨租户回滚或饥饿。</p>
 */
public final class ExpireAgreementsService implements ExpireAgreementsUseCase {
    /** 单租户单轮最多连续执行的批次数上限，防止极端大批量阻塞本轮其他租户。 */
    private static final int MAX_BATCHES_PER_TENANT = 50;
    private static final Logger LOG = System.getLogger(ExpireAgreementsService.class.getName());

    private final ScheduledOperations scheduled;
    private final AgreementBusinessClock clock;
    private final AgreementExpiryStore store;

    /**
     * @param scheduled 固定进程调度的统一对象准入端口
     * @param clock 按租户业务时区解析业务当日的时钟端口
     * @param store 分批锁定与更新到期协议的存储端口
     */
    public ExpireAgreementsService(ScheduledOperations scheduled, AgreementBusinessClock clock,
                                   AgreementExpiryStore store) {
        this.scheduled = Objects.requireNonNull(scheduled);
        this.clock = Objects.requireNonNull(clock);
        this.store = Objects.requireNonNull(store);
    }

    /** {@inheritDoc} */
    @Override
    public int expireDueAgreements() {
        Runnable authorize = () -> scheduled.require(OPERATION, AUTHORITY);
        authorize.run();
        var targets = store.candidateTenants(authorize);
        int total = 0;
        for (var target : targets) {
            try {
                total += expireTenant(target, authorize);
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, () -> "协议到期扫描在租户 " + target.tenantId() + " 执行失败："
                        + failure.getClass().getSimpleName());
            }
        }
        return total;
    }

    private int expireTenant(AgreementExpiryStore.TenantTarget target, Runnable authorize) {
        LocalDate today = clock.today(target.tenantId(), target.databaseNow());
        int expired = 0;
        for (int batch = 0; batch < MAX_BATCHES_PER_TENANT; batch++) {
            int updated = store.expireBatch(target.tenantId(), today, AgreementExpiryStore.BATCH_SIZE, authorize,
                    candidate -> candidate.head().expire(today, candidate.expiryDate()));
            expired += updated;
            if (updated < AgreementExpiryStore.BATCH_SIZE) {
                break;
            }
        }
        return expired;
    }
}
