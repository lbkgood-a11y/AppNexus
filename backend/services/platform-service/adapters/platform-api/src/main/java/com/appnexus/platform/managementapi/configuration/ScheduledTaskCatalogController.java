package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditSource;
import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement;
import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement.*;
import com.appnexus.platform.configuration.ScheduledTaskManagement.Rejected;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 平台任务目录管理入口，操作者来自平台认证，目标租户仅作为开放对象。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.PLATFORM_ADMINISTRATION)
@RequestMapping("/bff/platform/scheduled-catalog")
public class ScheduledTaskCatalogController {
    private final ScheduledTaskCatalogManagement catalog;

    /** @param catalog 平台目录管理用例 */
    public ScheduledTaskCatalogController(ScheduledTaskCatalogManagement catalog) {
        this.catalog = catalog;
    }

    /** 目标状态及最后读取的目录修订号。 */
    public record State(long revision, boolean enabled) {}

    /** 租户开放操作及最后读取的目录修订号。 */
    public record Opening(long revision, boolean open) {}

    @GetMapping
    @RecordAuditSource(table="scheduled_task_catalog", tenant=false)
    @OperationBinding(id="ScheduledTaskCatalog.list", reference=true, enforceDeclaredPermission=true)
    List<Entry> list(Authentication authentication, @RequestParam(defaultValue="0") int offset) {
        return catalog.list(actor(authentication), offset);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @OperationBinding(id="ScheduledTaskCatalog.create", reference=true, enforceDeclaredPermission=true)
    Entry create(Authentication authentication, @RequestBody Draft draft) {
        return catalog.create(actor(authentication), draft);
    }

    @PutMapping("/{id}/enabled")
    @OperationBinding(id="ScheduledTaskCatalog.enable", reference=true, enforceDeclaredPermission=true)
    Entry enable(Authentication authentication, @PathVariable UUID id, @RequestBody State state) {
        return catalog.setEnabled(actor(authentication), id, state.revision(), state.enabled());
    }

    @GetMapping("/{id}/tenants")
    @OperationBinding(id="ScheduledTaskCatalog.openTenants", reference=true, enforceDeclaredPermission=true)
    List<UUID> tenants(Authentication authentication, @PathVariable UUID id) {
        return catalog.openTenants(actor(authentication), id);
    }

    @PutMapping("/{id}/tenants/{tenant}")
    @OperationBinding(id="ScheduledTaskCatalog.setTenantOpen", reference=true, enforceDeclaredPermission=true)
    Entry setTenantOpen(Authentication authentication, @PathVariable UUID id, @PathVariable UUID tenant,
                        @RequestBody Opening opening) {
        return catalog.setTenantOpen(actor(authentication), id, opening.revision(), tenant, opening.open());
    }

    /** @return 目录配置的稳定错误响应 */
    @ExceptionHandler(Rejected.class)
    ResponseEntity<ProblemDetail> reject(Rejected rejected) {
        var status = switch (rejected.reason()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case MISSING -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        var body = ProblemDetail.forStatusAndDetail(status, switch (rejected.reason()) {
            case INVALID -> "目录配置无效";
            case MISSING -> "目录或开放租户不存在";
            case CONFLICT -> "目录编码重复或修订号已变化";
        });
        var code = switch (rejected.reason()) {
            case INVALID -> "SCHEDULED_TASK_CATALOG_INVALID";
            case MISSING -> "SCHEDULED_TASK_CATALOG_MISSING";
            case CONFLICT -> "SCHEDULED_TASK_CATALOG_CONFLICT";
        };
        body.setProperty("code", code);
        return ResponseEntity.status(status).body(body);
    }

    private static UUID actor(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }
}
