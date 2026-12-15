package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 审计事件专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class AuditEventDeclaration implements Provider {
    /** 统一审计查询是七个已授权审计来源的只读摘要，原始审计行由写入方维护。 */
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        Map<String,ObjectFieldModel.Field> fields=Map.ofEntries(
                field("items.source","TEXT","AuditQueriesMapper 固定 UNION 分支：平台管理、授权、失败、统一写操作、字典、参数、集成"),
                field("items.eventId","TEXT","AuditQueriesMapper 七个来源表的 id 转文本"),
                field("items.actor","TEXT","platform_administration_audit、access_authorization_audit、tenant_dictionary_audit 的 actor_account_id；tenant_parameter_audit、request_failure_audit 与 write_operation_audit 的 actor_id；integration_call_audit.client_id"),
                field("items.actorName","TEXT","经授权账号批量查询 actor 名称，客户端标识不解析为账号"),
                field("items.action","TEXT","管理、授权、字典及失败分支的 action；write_operation_audit.operation_id；参数分支固定动作；integration_call_audit.operation"),
                field("items.actionNameZh","TEXT","启动期从唯一业务对象 Provider 声明投影的中文操作名称；历史非操作码事件为空"),
                field("items.actionNameEn","TEXT","启动期从唯一业务对象 Provider 声明投影的英文操作名称；历史非操作码事件为空"),
                field("items.target","TEXT","平台管理与授权 target_id、write_operation_audit.target_id、字典 dictionary_id、参数 parameter_key；其他分支为空，并受统一目标字段保护"),
                field("items.traceId","TEXT","各来源 trace_id，字典分支为空"),
                field("items.status","INTEGER","集成记录 status、其余带请求关联的审计（含 write_operation_audit）response_status，字典分支为空"),
                field("items.responseTimeMs","LONG","来源审计（含 write_operation_audit）的 response_time_ms，字典分支为空"),
                field("items.occurredAt","TIMESTAMP","各来源 occurred_at，UTC 时间"),
                field("items.outcome","TEXT","固定 SQL 分支的提交结果、request_failure_audit.outcome、write_operation_audit.outcome 或集成响应分类"),
                field("items.reasonCode","TEXT","request_failure_audit.reason_code 与 write_operation_audit.reason_code；无诊断的分支为空"),
                field("page","INTEGER","服务端校验后的页码"),field("pageSize","INTEGER","服务端校验后的分页大小"),
                field("total","LONG","AuditQueriesMapper 在相同主体、租户及筛选条件下计数"));
        var read=new ObjectFieldModel.Access(fields.keySet(),Set.of());
        return new ObjectFieldModel(fields,Map.of("list",read,"platformList",read));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var target = new DataField("target", "审计目标", "Audit target", "IDENTIFIER", Set.of("HIDDEN"));
        var tenant = new DataAccess("TENANT", List.of(
                new DataResource("audit.tenant", "", "租户审计记录", "Tenant audit records", List.of(target))), Map.of());
        var access = new DataAccess("PLATFORM", List.of(
                new DataResource("audit.platform", "", "平台审计记录", "Platform audit records", List.of(target))), Map.of(), List.of(), tenant);
        return new Descriptor("AuditEvent", "审计事件", "Audit Event", "audit", 7, Category.LEDGER, List.of(), List.of(
                operation("AuditEvent", "list", "审计事件：查看列表", "Grant organization permissions", "organization.permission:grant",
                        new PageOperation("account/profile", "/account/profile", "审计事件：查看列表", "Grant organization permissions", "GET", "/api/audits")),
                operation("AuditEvent", "platformList", "查询审计中心", "Read audit center", "audit.entry:read",
                        new PageOperation("platform/audits", "/platform/audits", "查询审计中心", "Read audit center", "GET", "/bff/platform/audits"))), access);
    }
}
