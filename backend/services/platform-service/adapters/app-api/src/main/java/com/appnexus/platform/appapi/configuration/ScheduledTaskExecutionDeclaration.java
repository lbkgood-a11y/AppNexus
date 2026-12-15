package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import static com.appnexus.platform.appapi.configuration.ScheduledTaskPlanDeclaration.*;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import org.springframework.stereotype.Component;

/** 定时任务执行的唯一声明，尝试仅作为执行的内部子资源。 */
@Component
public final class ScheduledTaskExecutionDeclaration implements Provider {
    /** 状态、尝试、租约、审计及结果引用由调度服务维护；人员入口只接收立即执行幂等键。 */
    private static final Set<String> OUTPUT = Set.of("id","planRevision","triggerSource","scheduledAt","status",
            "startedAt","finishedAt","failureCode","snapshotId","createdBy","createdAt","updatedBy","updatedAt");
    private static final ObjectFieldModel MODEL = new ObjectFieldModel(Map.ofEntries(
            entry("id","UUID","scheduled_task_execution.id","执行 UUID，目标幂等键"),
            entry("tenantId","UUID","scheduled_task_execution.tenant_id","可信租户 UUID"),
            entry("planId","UUID","scheduled_task_execution.plan_id","同租户计划 UUID"),
            entry("planRevision","LONG","scheduled_task_execution.plan_revision","触发时的计划修订号"),
            entry("triggerSource","TEXT","scheduled_task_execution.trigger_source","触发来源，取值 SCHEDULE 或 MANUAL"),
            entry("scheduledAt","TIMESTAMP","scheduled_task_execution.scheduled_at","原自动触发时刻 UTC，立即执行为空"),
            entry("skippedFrom","TIMESTAMP","scheduled_task_execution.skipped_from","合并跳过区间的起点 UTC，单时点或正常执行可为空"),
            entry("requestedBy","UUID","scheduled_task_execution.requested_by","立即执行的可信发起账号，自动触发为空"),
            entry("requestKey","UUID","scheduled_task_execution.request_key","立即执行请求 UUID，自动触发为空"),
            entry("requestFingerprint","BINARY","scheduled_task_execution.request_fingerprint","立即执行请求意图的 SHA-256 摘要，自动触发为空"),
            entry("configurationSnapshot","JSON","scheduled_task_execution.configuration_snapshot","触发时不可变目标、参数、原规则和失败策略"),
            entry("status","TEXT","scheduled_task_execution.status","待领取、执行中、待重试、待核实、成功、失败或已跳过"),
            entry("availableAt","TIMESTAMP","scheduled_task_execution.available_at","首次领取或重试最早可领取 UTC 时间"),
            entry("leaseToken","UUID","scheduled_task_execution.lease_token","领取随机令牌，仅执行器可见"),
            entry("leaseUntil","TIMESTAMP","scheduled_task_execution.lease_until","领取租约 UTC 截止时间"),
            entry("startedAt","TIMESTAMP","scheduled_task_execution.started_at","首次领取 UTC 时间"),
            entry("finishedAt","TIMESTAMP","scheduled_task_execution.finished_at","执行进入终态的 UTC 时间"),
            entry("resultReference","JSON","scheduled_task_execution.result_reference","目标返回的受权业务结果类型和标识"),
            entry("failureCode","TEXT","scheduled_task_execution.failure_code","受控失败码或跳过原因码"),
            entry("createdBy","UUID","scheduled_task_execution.created_by","可信创建账号，自动触发为空"),
            entry("createdAt","TIMESTAMP","scheduled_task_execution.created_at","数据库生成的创建 UTC 时间"),
            entry("updatedBy","UUID","scheduled_task_execution.updated_by","可信修改账号，系统执行时可为空"),
            entry("updatedAt","TIMESTAMP","scheduled_task_execution.updated_at","数据库生成的最近修改 UTC 时间"),
            entry("attempt.id","UUID","scheduled_task_attempt.id","尝试 UUID"),
            entry("attempt.tenantId","UUID","scheduled_task_attempt.tenant_id","可信租户 UUID"),
            entry("attempt.executionId","UUID","scheduled_task_attempt.execution_id","所属同租户执行 UUID"),
            entry("attempt.attemptNo","INTEGER","scheduled_task_attempt.attempt_no","同一执行的尝试序号，从 1 开始"),
            entry("attempt.retrySource","TEXT","scheduled_task_attempt.retry_source","尝试来源，取值 INITIAL、AUTO 或 MANUAL"),
            entry("attempt.requestedBy","UUID","scheduled_task_attempt.requested_by","人工重试的可信请求账号，其余为空"),
            entry("attempt.startedAt","TIMESTAMP","scheduled_task_attempt.started_at","数据库生成的领取 UTC 时间"),
            entry("attempt.finishedAt","TIMESTAMP","scheduled_task_attempt.finished_at","尝试结束 UTC 时间"),
            entry("attempt.outcome","TEXT","scheduled_task_attempt.outcome","尝试结果，领取时为 RUNNING"),
            entry("attempt.failureCode","TEXT","scheduled_task_attempt.failure_code","受控失败码"),
            entry("attempt.errorSummary","TEXT","scheduled_task_attempt.error_summary","受控脱敏摘要，仅授权查询可读"),
            entry("attempt.createdBy","UUID","scheduled_task_attempt.created_by","可信创建账号，系统执行时可为空"),
            entry("attempt.createdAt","TIMESTAMP","scheduled_task_attempt.created_at","数据库生成的创建 UTC 时间"),
            entry("attempt.updatedBy","UUID","scheduled_task_attempt.updated_by","可信修改账号，系统执行时可为空"),
            entry("attempt.updatedAt","TIMESTAMP","scheduled_task_attempt.updated_at","数据库生成的最近修改 UTC 时间"),
            entry("activePlanId","UUID","scheduled_task_execution.active_plan_id","数据库根据执行状态生成的计划占用标识"),
            entry("snapshotId","UUID","scheduled_task_execution.result_reference","执行器产生的结果 JSON 中的 snapshotId")),
            Map.of("list",new ObjectFieldModel.Access(OUTPUT,Set.of()),
                    "run",new ObjectFieldModel.Access(OUTPUT,Set.of("requestKey"))));

    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    private static Map.Entry<String,ObjectFieldModel.Field> entry(String key,String type,String column,String origin) {
        return Map.entry(key,new ObjectFieldModel.Field(type,column+"，"+origin));
    }

    /** 先检查原始请求的键，再绑定 UUID；越界请求不启动计划。 */
    static java.util.UUID requestKey(Map<String,Object> body) {
        if (!MODEL.operations().get("run").writable().containsAll(body.keySet()) ||
                !(body.get("requestKey") instanceof String key)) throw invalid();
        try { return java.util.UUID.fromString(key); }
        catch (IllegalArgumentException failure) { throw invalid(); }
    }

    private static com.appnexus.platform.configuration.ScheduledTaskManagement.Rejected invalid() {
        return new com.appnexus.platform.configuration.ScheduledTaskManagement.Rejected(
                com.appnexus.platform.configuration.ScheduledTaskManagement.Rejection.INVALID);
    }

    /** 只在用例完成目标租户及操作检查后投影回执，历史结果允许缺少可选值。 */
    static Map<String,Object> result(String operation,com.appnexus.platform.configuration.ScheduledTaskManagement.Run run) {
        Map<String,Object> result=new java.util.LinkedHashMap<>();
        result.put("id",run.id());
        result.put("planRevision",run.planRevision());
        result.put("triggerSource",run.triggerSource());
        result.put("scheduledAt",run.scheduledAt());
        result.put("status",run.status());
        result.put("startedAt",run.startedAt());
        result.put("finishedAt",run.finishedAt());
        result.put("failureCode",run.failureCode());
        result.put("snapshotId",run.snapshotId());
        result.put("createdBy",run.createdBy());
        result.put("createdAt",run.createdAt());
        result.put("updatedBy",run.updatedBy());
        result.put("updatedAt",run.updatedAt());
        result.keySet().retainAll(MODEL.operations().get(operation).readable());
        return result;
    }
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
