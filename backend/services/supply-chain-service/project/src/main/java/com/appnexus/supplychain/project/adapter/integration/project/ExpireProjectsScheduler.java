package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.supplychain.project.api.project.ExpireProjectsUseCase;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 业务项目自动到期定时触发器。实例内原子布尔位保证单飞，多实例由存储层 {@code SKIP LOCKED} 互斥。
 */
public final class ExpireProjectsScheduler {
    private final ExpireProjectsUseCase useCase;
    private final boolean enabled;
    private final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * @param useCase 自动到期扫描用例
     * @param enabled 是否启用自动扫描，默认 {@code true}
     */
    public ExpireProjectsScheduler(ExpireProjectsUseCase useCase, boolean enabled) {
        this.useCase = Objects.requireNonNull(useCase);
        this.enabled = enabled;
    }

    /** 定时入口，周期由 {@code appnexus.supply-chain.project.expiry-interval} 控制。 */
    @Scheduled(fixedDelayString = "${appnexus.supply-chain.project.expiry-interval:PT1H}")
    public void runScheduledScan() {
        if (!enabled || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            useCase.expireDueProjects();
        } finally {
            running.set(false);
        }
    }
}
