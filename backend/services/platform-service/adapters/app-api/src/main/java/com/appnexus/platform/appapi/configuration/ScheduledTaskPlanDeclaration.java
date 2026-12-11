package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 租户定时任务计划的唯一对象与管理操作声明。 */
@Component
public final class ScheduledTaskPlanDeclaration implements Provider {
    static final String PAGE = "configuration/scheduled-tasks";
    static final String URI = "/api/" + PAGE;
    static final String RESOURCE = "configuration.scheduledtask";

    /** @return 计划与真实租户页面/API 对照 */
    @Override
    public Descriptor descriptor() {
        var object = "ScheduledTaskPlan";
        return new Descriptor(object, "定时任务计划", "Scheduled task plan", "configuration", 1,
            Category.CONFIGURATION, List.of(), List.of(
                operation("ScheduledTaskPlan", "list", "查看任务计划", "List schedules", RESOURCE + ":read",
                    page("查看任务计划", "List schedules", "GET", "")),
                operation("ScheduledTaskPlan", "catalogOptions", "查看可选任务目标", "List available task targets", RESOURCE + ":manage",
                    page("查看可选任务目标", "List available task targets", "GET", "/catalog-options")),
                operation("ScheduledTaskPlan", "create", "新建任务计划", "Create schedule", RESOURCE + ":manage",
                    page("新建任务计划", "Create schedule", "POST", "")),
                operation("ScheduledTaskPlan", "update", "编辑任务计划", "Edit schedule", RESOURCE + ":manage",
                    page("编辑任务计划", "Edit schedule", "PUT", "/{id}")),
                operation("ScheduledTaskPlan", "enable", "启停任务计划", "Toggle schedule", RESOURCE + ":manage",
                    page("启停任务计划", "Toggle schedule", "PUT", "/{id}/enabled")),
                operation("ScheduledTaskPlan", "preview", "预览触发时间", "Preview trigger times", RESOURCE + ":manage",
                    page("预览触发时间", "Preview trigger times", "POST", "/preview")), scan()),
            new DataAccess("TENANT", List.of(new DataResource(RESOURCE, "", "定时任务", "Scheduled tasks", List.of())), Map.of()));
    }

    private static Operation scan() {
        var id = com.appnexus.platform.configuration.ScheduledTaskManagement.SCAN_OPERATION;
        var permission = com.appnexus.platform.configuration.ScheduledTaskManagement.SCAN_AUTHORITY;
        var interaction = new com.appnexus.contracts.businessobject.InteractionContract(id, 1,
            "ScheduledTaskPlan", "scan", "扫描到期任务", "Scan due tasks",
            com.appnexus.contracts.businessobject.InteractionContract.Trigger.SCHEDULE, List.of());
        return new Operation("scan", "扫描到期任务", "Scan due tasks", permission, id, null, List.of(), interaction);
    }


    static PageOperation page(String zh, String en, String method, String suffix) {
        return new PageOperation(PAGE, "/" + PAGE, zh, en, method, URI + suffix);
    }
}
