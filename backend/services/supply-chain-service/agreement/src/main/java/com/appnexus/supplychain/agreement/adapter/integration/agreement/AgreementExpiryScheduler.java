package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 协议自动到期进程内定时触发器。
 *
 * <p>默认每小时在上一轮扫描结束后再次触发；本实例内通过原子布尔位保证单飞执行，
 * 多实例并发通过存储层 {@code FOR UPDATE SKIP LOCKED} 与乐观锁版本互不阻塞。</p>
 */
public final class AgreementExpiryScheduler {
    private final ExpireAgreementsUseCase useCase;
    private final boolean enabled;
    private final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * @param useCase 协议自动到期公开用例
     * @param enabled 是否启用自动定时扫描，默认 {@code true}；测试或灰度环境可按配置关闭自动触发
     */
    public AgreementExpiryScheduler(ExpireAgreementsUseCase useCase, boolean enabled) {
        this.useCase = Objects.requireNonNull(useCase);
        this.enabled = enabled;
    }

    /** 固定后台定时触发入口，无外部请求参数。 */
    @Scheduled(fixedDelayString = "${appnexus.supply-chain.agreement.expiry-interval:PT1H}")
    public void runScheduledScan() {
        if (!enabled || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            useCase.expireDueAgreements();
        } finally {
            running.set(false);
        }
    }
}
