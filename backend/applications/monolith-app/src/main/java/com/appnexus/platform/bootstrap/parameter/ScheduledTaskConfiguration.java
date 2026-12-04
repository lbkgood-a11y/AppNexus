package com.appnexus.platform.bootstrap.parameter;

import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import com.appnexus.platform.configuration.port.ScheduledInventorySnapshot;
import com.appnexus.bulkwarehousing.api.WarehouseInventorySnapshotUseCase;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import com.appnexus.platform.persistence.configuration.MyBatisScheduledTaskRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 定时任务领域装配与固定扫描入口。触发计算及事务由公开用例负责。 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Import({MyBatisScheduledTaskRepository.class, com.appnexus.platform.persistence.configuration.MyBatisScheduledTaskCatalogRepository.class})
public class ScheduledTaskConfiguration {
    /** @return 已装配同数据源适配器的定时任务用例 */
    @Bean
    ScheduledTaskManagement scheduledTaskManagement(ScheduledTaskRepository repository,
                                                    WarehouseInventorySnapshotUseCase inventory) {
        return ScheduledTaskManagement.create(repository, new ScheduledInventorySnapshot() {
            @Override public void validate(VerifiedTenantContext context, UUID warehouse) {
                inventory.validate(context, warehouse);
            }

            @Override public UUID capture(UUID tenant, UUID delegatedAccount, UUID warehouse, Instant triggerAt,
                                          ZoneId zone, VerifiedTenantContext manualContext) {
                var command = new WarehouseInventorySnapshotUseCase.Capture(tenant, delegatedAccount, warehouse, triggerAt, zone);
                return (manualContext == null ? inventory.capture(command) : inventory.captureFor(manualContext, command)).id();
            }
        });
    }

    /** @return 平台任务目录维护用例 */
    @Bean
    com.appnexus.platform.configuration.ScheduledTaskCatalogManagement scheduledTaskCatalogManagement(
            com.appnexus.platform.configuration.port.ScheduledTaskCatalogRepository repository) {
        return com.appnexus.platform.configuration.ScheduledTaskCatalogManagement.create(repository);
    }
    /** @return 只在组合应用内注册的后台入口 */
    @Bean
    Scan scheduledTaskScan(ScheduledTaskManagement tasks) {
        return new Scan(tasks);
    }

    /** 固定后台入口，无用户输入；进程内每轮扫描结束 5 秒后执行下一轮。 */
    record Scan(ScheduledTaskManagement tasks) {
        @Scheduled(fixedDelay = 5000)
        void tick() {
            tasks.scan();
        }
    }
}
