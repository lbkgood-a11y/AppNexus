package com.appnexus.masterdata.adapter.web.accountinggroup;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditNames;
import com.appnexus.contracts.operation.RecordAuditSource;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.*;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupManagement;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.StatusHistory;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 核算组 REST 入口；所有操作绑定声明由拦截器先行鉴权，租户及操作主体仅从可信请求属性提取。
 */
@RestController
@RequestMapping("/api/master-data/accounting-groups")
public final class AccountingGroupController {
    private final AccountingGroupManagement management;
    private final AccountingGroupReferences references;

    /**
     * @param management 核算组管理用例
     * @param references 核算组引用与默认带出用例
     */
    public AccountingGroupController(AccountingGroupManagement management,
                                     AccountingGroupReferences references) {
        this.management = management;
        this.references = references;
    }

    /**
     * 查询核算组分页；未传 keyword 时支持按 parentId / rootOnly 懒加载子节点。
     */
    @GetMapping
    @OperationBinding(id = "AccountingGroup.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditSource(table = "md_accounting_group", path = "rows")
    public ResponseEntity<Page> list(HttpServletRequest request,
                                     @RequestParam(required = false) String parentId,
                                     @RequestParam(defaultValue = "false") boolean rootOnly,
                                     @RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) Boolean enabled,
                                     @RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "50") int size) {
        return ok(management.list(context(request), parentId, rootOnly, keyword, enabled, page, size));
    }

    /**
     * 分页查询下游单据可选核算组（启用且授权可见，传入部门时过滤已关联项并置顶默认项）。
     */
    @GetMapping("/selectable")
    @OperationBinding(id = "AccountingGroup.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<SelectablePage> selectable(HttpServletRequest request,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String departmentId,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        return ok(management.selectablePage(context(request), keyword, departmentId, page, size));
    }

    /**
     * 查询指定部门当前启用的默认核算组，供协议等单据自动带出。
     */
    @GetMapping("/default-for-department")
    @OperationBinding(id = "AccountingGroup.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, Object>> defaultForDepartment(HttpServletRequest request,
                                                                    @RequestParam String departmentId) {
        var found = references.defaultForDepartment(context(request), departmentId);
        var body = new LinkedHashMap<String, Object>();
        body.put("found", found.isPresent());
        if (found.isPresent()) {
            var ref = found.get();
            var option = new LinkedHashMap<String, Object>();
            option.put("id", ref.id().toString());
            option.put("code", ref.code());
            option.put("name", ref.name());
            option.put("organizationId", ref.organizationId().toString());
            option.put("parentId", ref.parentId() == null ? null : ref.parentId().toString());
            option.put("path", ref.path());
            option.put("leaf", ref.leaf());
            option.put("version", ref.version());
            body.put("option", option);
        } else {
            body.put("option", null);
        }
        return ok(body);
    }

    /**
     * 查询可用作核算组所属组织的启用组织单元列表。
     */
    @GetMapping("/organization-options")
    @OperationBinding(id = "AccountingGroup.organizationOptions", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<List<OrganizationOption>> organizationOptions(
            HttpServletRequest request,
            @RequestParam(defaultValue = "read") String action) {
        return ok(management.organizationOptions(context(request), action));
    }

    /**
     * 读取单个核算组详情及可见适用部门。
     */
    @GetMapping("/{id}")
    @OperationBinding(id = "AccountingGroup.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditSource(table = "md_accounting_group")
    public ResponseEntity<GroupView> read(HttpServletRequest request, @PathVariable String id) {
        return ok(management.read(context(request), id));
    }

    /**
     * 新建核算组。
     */
    @PostMapping
    @OperationBinding(id = "AccountingGroup.create", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<GroupView> create(HttpServletRequest request, @RequestBody CreateInput input) {
        return ok(management.create(context(request), input));
    }

    /**
     * 修改核算组基本信息及所属组织、上级节点。
     */
    @PutMapping("/{id}")
    @OperationBinding(id = "AccountingGroup.update", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<GroupView> update(HttpServletRequest request,
                                         @PathVariable String id,
                                         @RequestBody UpdateInput input) {
        return ok(management.update(context(request), id, input));
    }

    /**
     * 移动核算组上级节点。
     */
    @PutMapping("/{id}/parent")
    @OperationBinding(id = "AccountingGroup.move", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<GroupView> move(HttpServletRequest request,
                                       @PathVariable String id,
                                       @RequestBody MoveInput input) {
        return ok(management.move(context(request), id, input));
    }

    /**
     * 启停核算组并记录启停历史。
     */
    @PutMapping("/{id}/status")
    @OperationBinding(id = "AccountingGroup.setStatus", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<GroupView> setStatus(HttpServletRequest request,
                                            @PathVariable String id,
                                            @RequestBody StatusInput input) {
        return ok(management.setStatus(context(request), id, input));
    }

    /**
     * 分页读取核算组启停历史。
     */
    @GetMapping("/{id}/status-history")
    @OperationBinding(id = "AccountingGroup.readStatusHistory", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"rows"})
    public ResponseEntity<StatusHistory.Page> readStatusHistory(HttpServletRequest request,
                                                                @PathVariable String id,
                                                                @RequestParam(defaultValue = "1") int page,
                                                                @RequestParam(defaultValue = "20") int size) {
        return ok(management.readStatusHistory(context(request), id, page, size));
    }

    /**
     * 查询核算组在当前操作者组织范围内可见的适用部门列表。
     */
    @GetMapping("/{id}/departments")
    @OperationBinding(id = "AccountingGroup.listDepartments", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<List<DepartmentLink>> listDepartments(HttpServletRequest request, @PathVariable String id) {
        return ok(management.listDepartments(context(request), id));
    }

    /**
     * 维护核算组适用的部门集合。
     */
    @PutMapping("/{id}/departments")
    @OperationBinding(id = "AccountingGroup.assignDepartments", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<GroupView> assignDepartments(HttpServletRequest request,
                                                    @PathVariable String id,
                                                    @RequestBody AssignDepartmentsInput input) {
        return ok(management.assignDepartments(context(request), id, input));
    }

    /** 将领域或契约拒绝映射为统一问题详情。 */
    @ExceptionHandler(Rejection.class)
    public ResponseEntity<ProblemDetail> reject(Rejection rejection) {
        var problem = ProblemDetail.forStatus(rejection.status());
        problem.setProperty("code", rejection.code());
        return ResponseEntity.status(rejection.status()).cacheControl(CacheControl.noStore()).body(problem);
    }

    /** 将行范围拒绝统一映射为 403 拒绝，不泄漏记录存在性。 */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ProblemDetail> denied() {
        var problem = ProblemDetail.forStatus(403);
        problem.setProperty("code", "BUSINESS_OBJECT_ACCESS_DENIED");
        return ResponseEntity.status(403).cacheControl(CacheControl.noStore()).body(problem);
    }

    private static VerifiedTenantContext context(HttpServletRequest request) {
        if (request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context) {
            return context;
        }
        throw new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
