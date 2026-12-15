package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditSource;
import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.configuration.ScheduledTaskManagement.*;
import com.appnexus.platform.security.AccountSettingsController;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 租户定时任务入口；操作权限由统一门禁解析，租户与账号仅取自会话上下文。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/api/configuration/scheduled-tasks")
public class ScheduledTaskController {
    private final ScheduledTaskManagement tasks;
    private final tools.jackson.databind.json.JsonMapper json;

    /** @param tasks 组合根装配的任务管理用例 */
    public ScheduledTaskController(ScheduledTaskManagement tasks, tools.jackson.databind.json.JsonMapper json) {
        this.tasks = tasks;
        this.json = json;
    }

    /** 修订号取上次读取的计划，修改并发时拒绝。 */
    public record Update(long revision, Definition definition) {}
    /** 启停显式传目标状态及当前配置修订号。 */
    public record Enable(long revision, boolean enabled) {}



    @GetMapping("/catalog-options")
    @OperationBinding(id="ScheduledTaskPlan.catalogOptions", reference=true, enforceDeclaredPermission=true)
    List<Map<String,Object>> catalogOptions(HttpServletRequest request) {
        return tasks.catalogOptions(context(request)).stream().map(option -> project("catalogOptions",option,"option.")).toList();
    }

    @GetMapping
    @RecordAuditSource(table="scheduled_task_plan")
    @OperationBinding(id="ScheduledTaskPlan.list", reference=true, enforceDeclaredPermission=true)
    List<Map<String,Object>> list(HttpServletRequest request, @RequestParam(defaultValue="0") int offset) {
        return tasks.plans(context(request), offset).stream().map(plan -> project("list",plan,"")).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @OperationBinding(id="ScheduledTaskPlan.create", reference=true, enforceDeclaredPermission=true)
    Map<String,Object> create(HttpServletRequest request, @RequestBody Map<String,Object> body) {
        return project("create",tasks.create(context(request),bind("create",body,"definition.",Definition.class)),"");
    }

    @PutMapping("/{id}")
    @OperationBinding(id="ScheduledTaskPlan.update", reference=true, enforceDeclaredPermission=true)
    Map<String,Object> update(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String,Object> body) {
        var input=bind("update",body,"",Update.class);
        return project("update",tasks.update(context(request), id, input.revision(), input.definition()),"");
    }

    @PutMapping("/{id}/enabled")
    @OperationBinding(id="ScheduledTaskPlan.enable", reference=true, enforceDeclaredPermission=true)
    Map<String,Object> enable(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String,Object> body) {
        var input=bind("enable",body,"",Enable.class);
        return project("enable",tasks.enable(context(request), id, input.revision(), input.enabled()),"");
    }

    @PostMapping("/preview")
    @OperationBinding(id="ScheduledTaskPlan.preview", reference=true, enforceDeclaredPermission=true)
    List<Instant> preview(HttpServletRequest request, @RequestBody Map<String,Object> body) {
        var values=tasks.preview(context(request),bind("preview",body,"definition.",Definition.class)); return ScheduledTaskPlanDeclaration.access("preview").readable().contains("previewTime") ? values : List.of();
    }

    @PostMapping("/{id}/runs")
    @OperationBinding(id="ScheduledTaskExecution.run", reference=true, enforceDeclaredPermission=true)
    Map<String,Object> run(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String,Object> input) {
        return ScheduledTaskExecutionDeclaration.result("run",tasks.run(context(request), id, ScheduledTaskExecutionDeclaration.requestKey(input)));
    }

    @GetMapping("/{id}/runs")
    @OperationBinding(id="ScheduledTaskExecution.list", reference=true, enforceDeclaredPermission=true)
    List<Map<String,Object>> runs(HttpServletRequest request, @PathVariable UUID id, @RequestParam(defaultValue="0") int offset) {
        return tasks.runs(context(request), id, offset).stream().map(run -> ScheduledTaskExecutionDeclaration.result("list",run)).toList();
    }

    private Map<String,Object> project(String operation,Object result,String prefix) {
        return ScheduledTaskPlanDeclaration.access(operation).project(json.convertValue(result,Map.class),prefix);
    }

    private <T> T bind(String operation,Map<String,Object> body,String prefix,Class<T> type) {
        if (!ScheduledTaskPlanDeclaration.access(operation).accepts(body,prefix)) throw new Rejected(Rejection.INVALID);
        try { return json.convertValue(body,type); }
        catch (IllegalArgumentException | tools.jackson.core.JacksonException failure) { throw new Rejected(Rejection.INVALID); }
    }

    /** @return 稳定的业务拒绝响应，仅显示受控文案 */
    @ExceptionHandler(Rejected.class)
    org.springframework.http.ResponseEntity<org.springframework.http.ProblemDetail> reject(Rejected rejected) {
        var status = switch (rejected.reason()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case MISSING -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        var detail = org.springframework.http.ProblemDetail.forStatusAndDetail(status, switch (rejected.reason()) {
            case INVALID -> "任务配置无效或已无可用触发时间";
            case MISSING -> "任务不存在";
            case CONFLICT -> "任务已被修改，请重新加载";
        });
        var code = switch (rejected.reason()) {
            case INVALID -> "SCHEDULED_TASK_INVALID";
            case MISSING -> "SCHEDULED_TASK_MISSING";
            case CONFLICT -> "SCHEDULED_TASK_CONFLICT";
        };
        detail.setProperty("code", code);
        return org.springframework.http.ResponseEntity.status(status).body(detail);
    }

    private static VerifiedTenantContext context(HttpServletRequest request) {
        if (request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context) {
            return context;
        }
        throw AccountSettingsController.problem(HttpStatus.CONFLICT, "TENANT_REQUIRED", "请选择有效租户");
    }
}
