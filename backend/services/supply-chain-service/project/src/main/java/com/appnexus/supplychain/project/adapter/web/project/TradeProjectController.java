package com.appnexus.supplychain.project.adapter.web.project;

import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.PATH;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.data.DataContract;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditNames;
import com.appnexus.contracts.operation.ResponseReferenceNames;
import com.appnexus.contracts.operation.ResponseReferenceNames.Binding;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectData.ProjectDraft;
import com.appnexus.supplychain.project.api.project.ProjectReferences;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Filter;
import com.appnexus.supplychain.project.api.project.TradeProjectManagement;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 以销定购与以购定销（含统购分销）菜单共用的业务项目受控 HTTP 入口。 */
@RestController
public final class TradeProjectController {
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private final ReadTradeProjectsUseCase reader;
    private final TradeProjectManagement management;
    private final ProjectReferences references;

    /**
     * @param reader 受控查询用例
     * @param management 受控写命令用例
     * @param references 已生效项目引用用例
     */
    public TradeProjectController(ReadTradeProjectsUseCase reader, TradeProjectManagement management,
                                  ProjectReferences references) {
        this.reader = reader;
        this.management = management;
        this.references = references;
    }

    /** 查询指定业务日期可供合同引用的已生效项目。 */
    @GetMapping(ProjectReferences.PATH)
    @OperationBinding(id = "TradeProject.reference", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<ProjectReferences.Page> references(HttpServletRequest request,
            @RequestParam(required = false) String side,
            @RequestParam(required = false) String projectKind,
            @RequestParam(required = false) UUID companyId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return response(references.effective(context(request),
                new ProjectReferences.ReferenceQuery(side, projectKind, companyId, businessDate, keyword, page, pageSize)));
    }

    /** 分页查询项目列表。 */
    @GetMapping(PATH)
    @OperationBinding(id = "TradeProject.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"rows"})
    @ResponseReferenceNames({
        @Binding(path = "rows", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "rows", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "rows", type = "person", id = "staffId", name = "staffName")
    })
    public ResponseEntity<ReadTradeProjectsUseCase.Page> list(HttpServletRequest request,
            @RequestParam(required = false) String projectKind,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pendingAction,
            @RequestParam(required = false) String tradeType,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(defaultValue = "updatedAt") String sort) {
        return response(reader.list(context(request),
                new Filter(projectKind, status, pendingAction, tradeType, companyId, keyword,
                        effectiveFrom, effectiveTo, page, pageSize, sort)));
    }

    /** 读取项目详情（头 + 当前生效修订 + 工作修订）。 */
    @GetMapping(PATH + "/{id}")
    @OperationBinding(id = "TradeProject.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"header", "current.header", "working.header"})
    @ResponseReferenceNames({
        @Binding(path = "header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "current.header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "current.header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "current.header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "current.header", type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(path = "current.header", type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName"),
        @Binding(path = "working.header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "working.header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "working.header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "working.header", type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(path = "working.header", type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName")
    })
    public ResponseEntity<ReadTradeProjectsUseCase.Detail> detail(HttpServletRequest request, @PathVariable UUID id) {
        return response(reader.detail(context(request), id));
    }

    /** 查询项目已生效及封存历史修订摘要。 */
    @GetMapping(PATH + "/{id}/revisions")
    @OperationBinding(id = "TradeProject.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<List<Map<String, Object>>> revisions(HttpServletRequest request, @PathVariable UUID id) {
        return response(reader.revisions(context(request), id));
    }

    /** 读取指定版本号的历史修订快照。 */
    @GetMapping(PATH + "/{id}/revisions/{revisionNo}")
    @OperationBinding(id = "TradeProject.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<ReadTradeProjectsUseCase.Revision> revision(HttpServletRequest request,
            @PathVariable UUID id, @PathVariable int revisionNo) {
        return response(reader.revision(context(request), id, revisionNo));
    }

    /** 查询项目审批轮次记录。 */
    @GetMapping(PATH + "/{id}/approvals")
    @OperationBinding(id = "TradeProject.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<List<Map<String, Object>>> approvals(HttpServletRequest request, @PathVariable UUID id) {
        return response(reader.approvals(context(request), id));
    }

    /** 新建项目草稿。 */
    @PostMapping(PATH)
    @OperationBinding(id = "TradeProject.create", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, String>> create(HttpServletRequest request, @RequestBody ProjectDraft draft) {
        UUID id = management.create(context(request), draft);
        return ResponseEntity.created(URI.create(PATH + "/" + id))
                .cacheControl(CacheControl.noStore())
                .body(Map.of("id", id.toString()));
    }

    /** 替换保存工作修订草稿。 */
    @PutMapping(PATH + "/{id}")
    @OperationBinding(id = "TradeProject.update", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> update(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam long version, @RequestBody ProjectDraft draft) {
        management.update(context(request), id, version, draft);
        return noContent();
    }

    /** 物理删除从未生效的草稿。 */
    @DeleteMapping(PATH + "/{id}")
    @OperationBinding(id = "TradeProject.delete", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable UUID id, @RequestParam long version) {
        management.delete(context(request), id, version);
        return noContent();
    }

    /** 将工作修订的采购明细复制到销售明细并建立关联。 */
    @PostMapping(PATH + "/{id}:copy-pur-lines")
    @OperationBinding(id = "TradeProject.copyPurLines", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, Integer>> copyPurLines(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody CopyPurLinesRequest body) {
        int copied = management.copyPurLines(context(request), id, body.version(),
                body.saleCategory(), body.replaceExisting());
        return response(Map.of("copiedCount", copied));
    }

    /** 提交新建审批。 */
    @PostMapping(PATH + "/{id}:submit")
    @OperationBinding(id = "TradeProject.submit", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> submit(HttpServletRequest request, @PathVariable UUID id,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @RequestBody VersionRequest body) {
        management.submit(context(request), id, body.version(), requestId(key));
        return noContent();
    }

    /** 发起变更草稿。 */
    @PostMapping(PATH + "/{id}:change")
    @OperationBinding(id = "TradeProject.change", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, String>> change(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        UUID workingRevisionId = management.change(context(request), id, body.version());
        return response(Map.of("workingRevisionId", workingRevisionId.toString()));
    }

    /** 放弃未提交的变更草稿。 */
    @PostMapping(PATH + "/{id}:discard-change")
    @OperationBinding(id = "TradeProject.discardChange", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> discardChange(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        management.discardChange(context(request), id, body.version());
        return noContent();
    }

    /** 提交变更审批。 */
    @PostMapping(PATH + "/{id}:submit-change")
    @OperationBinding(id = "TradeProject.submitChange", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> submitChange(HttpServletRequest request, @PathVariable UUID id,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @RequestBody VersionRequest body) {
        management.submitChange(context(request), id, body.version(), requestId(key));
        return noContent();
    }

    /** 提交终止审批。 */
    @PostMapping(PATH + "/{id}:terminate")
    @OperationBinding(id = "TradeProject.terminate", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> terminate(HttpServletRequest request, @PathVariable UUID id,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
            @RequestBody TerminateRequest body) {
        management.terminate(context(request), id, body.version(), body.terminationDate(), body.reason(), requestId(key));
        return noContent();
    }

    /** 完结已生效项目。 */
    @PostMapping(PATH + "/{id}:complete")
    @OperationBinding(id = "TradeProject.complete", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> complete(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        management.complete(context(request), id, body.version());
        return noContent();
    }

    /** 重开已完结项目。 */
    @PostMapping(PATH + "/{id}:reopen")
    @OperationBinding(id = "TradeProject.reopen", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> reopen(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        management.reopen(context(request), id, body.version());
        return noContent();
    }

    /** 业务拒绝映射到标准 RFC 7807 问题体。 */
    @ExceptionHandler(Rejection.class)
    public ResponseEntity<ProblemDetail> rejection(Rejection error) {
        var result = problem(error.status(), error.getMessage());
        if (error instanceof ProjectRejection rejection) {
            if (rejection.field() != null) {
                result.getBody().setProperty("field", rejection.field());
            }
            if (rejection.detail() != null) {
                result.getBody().setProperty("detail", rejection.detail());
            }
        }
        return result;
    }

    /** 审批契约字段校验异常。 */
    @ExceptionHandler(DataContract.Violation.class)
    public ResponseEntity<ProblemDetail> violation(DataContract.Violation error) {
        var result = problem(400, "PROJECT_INVALID");
        result.getBody().setProperty("field", error.path());
        return result;
    }

    /** 安全异常映射为无泄露的 403 拒绝。 */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ProblemDetail> denied() {
        return problem(403, "PROJECT_ACCESS_DENIED");
    }

    private static VerifiedTenantContext context(HttpServletRequest request) {
        if (request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context) {
            return context;
        }
        throw new Rejection(403, "PROJECT_ACCESS_DENIED");
    }

    private static UUID requestId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ProjectRejection(400, "PROJECT_INVALID", IDEMPOTENCY_KEY, "必须提供 UUID 格式的幂等键");
        }
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static ResponseEntity<ProblemDetail> problem(int status, String code) {
        var detail = ProblemDetail.forStatus(status);
        detail.setProperty("code", code);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(detail);
    }

    /** 仅包含乐观版本的请求体。 */
    record VersionRequest(long version) {
    }

    /** 复制采购明细到销售明细请求体。 */
    record CopyPurLinesRequest(long version, String saleCategory, boolean replaceExisting) {
    }

    /** 终止审批申请请求体。 */
    record TerminateRequest(long version, LocalDate terminationDate, String reason) {
    }
}
