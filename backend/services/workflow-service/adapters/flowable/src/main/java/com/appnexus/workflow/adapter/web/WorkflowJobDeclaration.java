package com.appnexus.workflow.adapter.web;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/** 流程作业专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@ConditionalOnProperty(name = "app.workflow.engine.enabled", havingValue = "true")
public final class WorkflowJobDeclaration implements Provider {
    private static final ObjectFieldModel MODEL = new ObjectFieldModel(Map.ofEntries(
            column("id","TEXT","id","服务端稳定作业标识"),
            column("tenantId","TEXT","tenant_id","可信流程租户"),
            column("instanceId","TEXT","instance_id","所属流程实例"),
            column("nodeId","TEXT","node_id","触发作业的节点"),
            column("executionId","TEXT","execution_id","流程引擎执行标识"),
            column("capability","TEXT","capability","节点绑定的能力"),
            column("kind","TEXT","kind","业务运行时选择的作业类型"),
            column("payload","TEXT","payload","业务运行时固化的交付内容"),
            column("state","TEXT","state","服务端作业状态机"),
            column("attempts","INTEGER","attempts","领取成功后递增，人工恢复时归零"),
            column("maxAttempts","INTEGER","max_attempts","服务端重试配置"),
            column("dueAt","TIMESTAMP","due_at","数据库调度时间"),
            column("deadline","TIMESTAMP","deadline","业务时限及恢复逻辑"),
            column("leaseToken","TEXT","lease_token","服务端领取租约"),
            column("leaseUntil","TIMESTAMP","lease_until","数据库计算的租约期限"),
            column("result","TEXT","result","能力执行结果"),
            column("errorCode","TEXT","error_code","服务端交付诊断"),
            column("createdBy","UUID","created_by","可信创建账号，可空"),
            column("updatedBy","UUID","updated_by","可信修改账号，可空"),
            column("createdAt","TIMESTAMP","created_at","数据库 UTC 时间"),
            column("updatedAt","TIMESTAMP","updated_at","数据库 UTC 时间"),
            Map.entry("reason",new ObjectFieldModel.Field("TEXT","retry 请求的人工恢复原因，进入流程审计")),
            Map.entry("retried",new ObjectFieldModel.Field("BOOLEAN","WorkflowRuntime.retry 成功事务或其幂等回执"))),
            Map.of("retry",new ObjectFieldModel.Access(Set.of("retried"),Set.of("reason")),
                    "process",new ObjectFieldModel.Access(Set.of(),Set.of())));

    private static Map.Entry<String,ObjectFieldModel.Field> column(String key,String type,String column,String origin) {
        return Map.entry(key,new ObjectFieldModel.Field(type,"wf_job."+column+"，"+origin));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}

    /** HTTP 接口只允许提交恢复原因，状态、租约和可信主体均由原用例维护。 */
    static String reason(Map<String,Object> input) {
        if (!MODEL.operations().get("retry").writable().containsAll(input.keySet())
                || !(input.get("reason") instanceof String value)) throw new IllegalArgumentException("恢复参数无效");
        return value;
    }

    /** 从授权并提交的原用例回执中选择当前操作可读字段。 */
    static Map<String,Object> receipt(Object result) {
        if (!(result instanceof Map<?,?> values)) throw new IllegalStateException("恢复回执类型不匹配");
        Map<String,Object> output = new java.util.LinkedHashMap<>();
        for (String field : MODEL.operations().get("retry").readable()) {
            if (values.containsKey(field)) output.put(field,values.get(field));
        }
        return output;
    }

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("workflow.job", "", "流程作业", "Workflow jobs", List.of())), Map.of());
        return new Descriptor("WorkflowJob", "流程作业", "Workflow Job", "workflow", 2, Category.LEDGER, List.of(), List.of(
                operation("WorkflowJob", "retry", "流程作业：重试", "Retry job", "workflow:operate",
                        new PageOperation("workflow/index", "/workflow/center", "流程作业：重试", "Retry job", "POST", "/api/workflow/jobs/{id}/retry")), scheduledProcessing()), access);
    }
    private Operation scheduledProcessing(){
        String id=com.appnexus.workflow.api.WorkflowManagement.PROCESS_JOBS;
        var interaction=new com.appnexus.contracts.businessobject.InteractionContract(id,1,"WorkflowJob","process",
            "处理流程作业","Process workflow jobs",com.appnexus.contracts.businessobject.InteractionContract.Trigger.SCHEDULE,List.of());
        return new Operation("process","处理流程作业","Process workflow jobs",
            com.appnexus.workflow.api.WorkflowManagement.JOB_WORKER_AUTHORITY,id,null,List.of(),interaction);
    }
}
