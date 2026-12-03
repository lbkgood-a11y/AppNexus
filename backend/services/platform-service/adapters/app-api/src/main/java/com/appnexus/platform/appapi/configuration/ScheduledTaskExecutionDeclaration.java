package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import static com.appnexus.platform.appapi.configuration.ScheduledTaskPlanDeclaration.*;
import java.util.List;
import org.springframework.stereotype.Component;

/** 定时任务执行的唯一声明，尝试仅作为执行的内部子资源。 */
@Component
public final class ScheduledTaskExecutionDeclaration implements Provider {
    /** @return 执行历史与立即执行操作，复用计划资源对应的角色许可 */
    @Override
    public Descriptor descriptor() {
        var object = "ScheduledTaskExecution";
        return new Descriptor(object, "定时任务执行", "Scheduled task execution", "configuration", 1,
            Category.LEDGER, List.of(), List.of(
                operation("ScheduledTaskExecution", "list", "查看执行记录", "List task runs", RESOURCE + ":read",
                    page("查看执行记录", "List task runs", "GET", "/{id}/runs")),
                operation("ScheduledTaskExecution", "run", "立即执行任务", "Run task now", RESOURCE + ":run",
                    page("立即执行任务", "Run task now", "POST", "/{id}/runs"))));
    }
}
