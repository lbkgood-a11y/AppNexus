package com.appnexus.platform.bootstrap.parameter;

import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.port.ScheduledTaskRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import com.appnexus.platform.persistence.configuration.MyBatisScheduledTaskRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 定时任务领域装配与固定扫描入口。触发计算及事务由公开用例负责。 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Import(MyBatisScheduledTaskRepository.class)
public class ScheduledTaskConfiguration {
    /** @return 已装配同数据源适配器的定时任务用例 */
    @Bean
    ScheduledTaskManagement scheduledTaskManagement(ScheduledTaskRepository repository) {
        return ScheduledTaskManagement.create(repository);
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
