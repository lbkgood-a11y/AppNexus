package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 租户定时任务计划的唯一对象与管理操作声明。 */
@Component
public final class ScheduledTaskPlanDeclaration implements Provider {
    private static final ObjectFieldModel MODEL = model();

    /** 计划参数限于七个定义字段；扫描不接收用户输入或返回内部调度状态。 */
    private static ObjectFieldModel model() {
        var definition=Set.of("definition.name","definition.startsAt","definition.intervalMinutes","definition.catalogId",
                "definition.warehouseId","definition.timeZone","definition.dailyTime");
        var response=new java.util.HashSet<>(definition);
        response.addAll(Set.of("id","enabled","revision","nextTriggerAt","createdBy","createdAt","updatedBy","updatedAt","targetKey","runAccountId"));
        var update=new java.util.HashSet<>(definition);
        update.add("revision");
        var list=new java.util.HashSet<>(response);
        list.addAll(Set.of("audit.createdBy","audit.createdAt","audit.updatedBy","audit.updatedAt","audit.createdByName","audit.updatedByName"));
        return new ObjectFieldModel(Map.ofEntries(
            field("id","UUID","scheduled_task_plan.id","计划 UUID"),
            field("tenantId","UUID","scheduled_task_plan.tenant_id","可信租户 UUID"),
            field("definition.name","TEXT","scheduled_task_plan.name","租户内展示名称"),
            field("description","TEXT","scheduled_task_plan.description","计划说明，默认空"),
            field("enabled","BOOLEAN","scheduled_task_plan.enabled","是否自动触发，新建默认暂停"),
            field("revision","LONG","scheduled_task_plan.revision","配置修订号，从 1 开始，扫描推进不增加修订号"),
            field("targetType","TEXT","scheduled_task_plan.target_type","受控目标类别，取值 ACTION 或 WORKFLOW"),
            field("targetKey","TEXT","scheduled_task_plan.target_key","目标公开契约标识"),
            field("targetVersion","INTEGER","scheduled_task_plan.target_version","固定目标契约版本，从 1 开始"),
            field("parameters","JSON","scheduled_task_plan.parameters","版本化目标参数，仅存受控引用和结构化输入"),
            field("triggerKind","TEXT","scheduled_task_plan.trigger_kind","计划类型，取值 ONCE、INTERVAL 或 CRON"),
            field("definition.timeZone","TEXT","scheduled_task_plan.time_zone","IANA 计划时区"),
            field("definition.startsAt","TIMESTAMP","scheduled_task_plan.starts_at","单次执行时刻或固定间隔锚点，UTC"),
            field("definition.intervalMinutes","INTEGER","scheduled_task_plan.interval_minutes","固定间隔分钟数，最小值 1，仅间隔计划使用"),
            field("cronExpression","TEXT","scheduled_task_plan.cron_expression","分钟粒度 Quartz Cron，仅 Cron 计划使用"),
            field("nextTriggerAt","TIMESTAMP","scheduled_task_plan.next_trigger_at","尚未处理的下一触发时刻，UTC，暂停或执行完成后可为空"),
            field("catchUpSeconds","INTEGER","scheduled_task_plan.catch_up_seconds","漏跑补跑窗口秒数，默认 0 表示跳过"),
            field("timeoutSeconds","INTEGER","scheduled_task_plan.timeout_seconds","单次尝试等待上限，单位秒，由目标和部署限制"),
            field("maxRetries","INTEGER","scheduled_task_plan.max_retries","最大自动重试次数，默认 0"),
            field("retryDelaySeconds","INTEGER","scheduled_task_plan.retry_delay_seconds","自动重试等待秒数，默认 0，未开启重试时不使用"),
            field("createdBy","UUID","scheduled_task_plan.created_by","可信创建账号，系统执行时可为空"),
            field("createdAt","TIMESTAMP","scheduled_task_plan.created_at","数据库生成的创建 UTC 时间"),
            field("updatedBy","UUID","scheduled_task_plan.updated_by","可信修改账号，系统执行时可为空"),
            field("updatedAt","TIMESTAMP","scheduled_task_plan.updated_at","数据库生成的最近修改 UTC 时间"),
            field("definition.catalogId","UUID","scheduled_task_plan.catalog_id","创建或修改时选择的已开放目录项"),
            field("runAccountId","UUID","scheduled_task_plan.run_account_id","服务端确认的目标委托账号"),
            field("definition.warehouseId","UUID","scheduled_task_plan.warehouse_id","经仓储授权校验的仓库"),
            field("definition.dailyTime","TEXT","scheduled_task_plan.daily_time","每日触发的本地时刻"),
            field("option.id","UUID","scheduled_task_catalog.id","本租户获准使用的启用目录项"),
            field("option.nameZh","TEXT","scheduled_task_catalog.name_zh","目录中文名称"),
            field("option.nameEn","TEXT","scheduled_task_catalog.name_en","目录英文名称"),
            field("option.targetKey","TEXT","scheduled_task_catalog.target_key","执行目标标识"),
            field("previewTime","TIMESTAMP","ScheduledTaskManagement.preview","根据定义计算的未来触发时刻"),
            field("audit.createdBy","UUID","scheduled_task_plan.created_by","统一记录审计响应补充投影"),
            field("audit.createdAt","TIMESTAMP","scheduled_task_plan.created_at","统一记录审计响应补充投影"),
            field("audit.updatedBy","UUID","scheduled_task_plan.updated_by","统一记录审计响应补充投影"),
            field("audit.updatedAt","TIMESTAMP","scheduled_task_plan.updated_at","统一记录审计响应补充投影"),
            field("audit.createdByName","TEXT","scheduled_task_plan.created_by","统一记录审计响应补充投影"),
            field("audit.updatedByName","TEXT","scheduled_task_plan.updated_by","统一记录审计响应补充投影")),
                Map.of("list",new ObjectFieldModel.Access(list,Set.of()),
                       "catalogOptions",new ObjectFieldModel.Access(Set.of("option.id","option.nameZh","option.nameEn","option.targetKey"),Set.of()),
                       "create",new ObjectFieldModel.Access(response,definition),"update",new ObjectFieldModel.Access(response,update),
                       "enable",new ObjectFieldModel.Access(response,Set.of("revision","enabled")),
                       "preview",new ObjectFieldModel.Access(Set.of("previewTime"),definition),
                       "scan",new ObjectFieldModel.Access(Set.of(),Set.of())));
    }

    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source,String origin){
        return Map.entry(key,new ObjectFieldModel.Field(type,source+"，"+origin));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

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
