package com.appnexus.supplychain.agreement.adapter.web.agreement;

import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.PATH;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.data.DataContract;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditNames;
import com.appnexus.contracts.operation.ResponseReferenceNames;
import com.appnexus.contracts.operation.ResponseReferenceNames.Binding;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData;
import com.appnexus.supplychain.agreement.api.agreement.AgreementManagement;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.Filter;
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
import org.springframework.web.bind.annotation.*;

/** 三类协议管理页面共用受控 HTTP 入口，租户及成员只取宿主认证属性。 */
@RestController
public final class SupplyAgreementController {
    /** 提交审批类命令的幂等键请求头。 */
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private final ReadAgreementsUseCase agreements;
    private final AgreementManagement management;
    private final AgreementReferences references;

    /** @param agreements 受控查询用例 @param management 受控草稿命令用例 @param references 受控下游引用 */
    public SupplyAgreementController(ReadAgreementsUseCase agreements, AgreementManagement management,
                                     AgreementReferences references) {
        this.agreements = agreements;
        this.management = management;
        this.references = references;
    }

    /**
     * 查询指定业务日期可用的生效协议。
     * @param request 已认证请求
     * @param side 必填业务侧，PURCHASE 或 SALES
     * @param partnerId 必填同侧客商 UUID
     * @param businessDate 必填业务日期，ISO 8601
     * @param agreementType 可选协议类型
     * @param counterpartyId 可选独立协议方 UUID
     * @param companyId 可选法人组织 UUID
     * @param keyword 可选协议号片段，最多 100 字符
     * @param page 页码，默认 1
     * @param pageSize 每页条数，默认 20，最大 200
     * @return 禁止缓存的引用分页
     */
    @GetMapping(AgreementReferences.PATH)
    @OperationBinding(id = "SupplyAgreement.reference", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<AgreementReferences.Page> references(HttpServletRequest request,
            @RequestParam String side, @RequestParam UUID partnerId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
            @RequestParam(required = false) String agreementType,
            @RequestParam(required = false) UUID counterpartyId,
            @RequestParam(required = false) UUID companyId, @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int pageSize) {
        return response(references.effective(context(request), new AgreementReferences.ReferenceQuery(side,
                partnerId, agreementType, counterpartyId, companyId, businessDate, keyword, page, pageSize)));
    }

    /** 查询指定类型协议；页码默认 1，页容量默认 20，排序默认按更新时间降序。 */
    @GetMapping(PATH)
    @OperationBinding(id = "SupplyAgreement.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"rows"})
    @ResponseReferenceNames({
        @Binding(path = "rows", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "rows", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "rows", type = "person", id = "staffId", name = "staffName")
    })
    public ResponseEntity<ReadAgreementsUseCase.Page> list(HttpServletRequest request,
            @RequestParam String agreementType, @RequestParam(required = false) String status,
            @RequestParam(required = false) String pendingAction, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UUID counterpartyId, @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveTo,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(defaultValue = "updatedAt") String sort) {
        var filter = new Filter(agreementType, status, pendingAction, keyword, counterpartyId, companyId,
                effectiveFrom, effectiveTo, page, pageSize, sort);
        return response(agreements.list(context(request), filter));
    }

    /** @param request 已认证请求 @param id 协议 UUID @return 受控协议详情 */
    @GetMapping(PATH + "/{id}")
    @OperationBinding(id = "SupplyAgreement.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"header", "current.header", "working.header"})
    @ResponseReferenceNames({
        @Binding(path = "header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "current.header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "current.header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "current.header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "current.header", type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(path = "current.header", type = "dictionary:supply_agreement_nature", id = "agreementNature", uuid = false, name = "agreementNatureName"),
        @Binding(path = "current.header", type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName"),
        @Binding(path = "current.header", type = "dictionary:supply_signing_type", id = "signingType", uuid = false, name = "signingTypeName"),
        @Binding(path = "current.header", type = "dictionary:supply_commission_basis", id = "commissionBasis", uuid = false, name = "commissionBasisName"),
        @Binding(path = "current.settlements", type = "dictionary:supply_settlement_timing", id = "timing", uuid = false, name = "timingName"),
        @Binding(path = "current.settlements", type = "dictionary:supply_payment_method", id = "paymentMethod", uuid = false, name = "paymentMethodName"),
        @Binding(path = "current.settlements", type = "dictionary:supply_due_date_basis", id = "dueDateBasis", uuid = false, name = "dueDateBasisName"),
        @Binding(path = "working.header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "working.header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "working.header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "working.header", type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(path = "working.header", type = "dictionary:supply_agreement_nature", id = "agreementNature", uuid = false, name = "agreementNatureName"),
        @Binding(path = "working.header", type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName"),
        @Binding(path = "working.header", type = "dictionary:supply_signing_type", id = "signingType", uuid = false, name = "signingTypeName"),
        @Binding(path = "working.header", type = "dictionary:supply_commission_basis", id = "commissionBasis", uuid = false, name = "commissionBasisName"),
        @ResponseReferenceNames.Binding(path = "working.settlements", type = "dictionary:supply_settlement_timing", id = "timing", uuid = false, name = "timingName"),
        @ResponseReferenceNames.Binding(path = "working.settlements", type = "dictionary:supply_payment_method", id = "paymentMethod", uuid = false, name = "paymentMethodName"),
        @ResponseReferenceNames.Binding(path = "working.settlements", type = "dictionary:supply_due_date_basis", id = "dueDateBasis", uuid = false, name = "dueDateBasisName")
    })
    public ResponseEntity<ReadAgreementsUseCase.Detail> detail(HttpServletRequest request, @PathVariable UUID id) {
        return response(agreements.detail(context(request), id));
    }

    /** @param request 已认证请求 @param id 协议 UUID @return 受控修订列表 */
    @GetMapping(PATH + "/{id}/revisions")
    @OperationBinding(id = "SupplyAgreement.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {""})
    @ResponseReferenceNames({
        @Binding(type = "organization", id = "companyId", name = "companyName"),
        @Binding(type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(type = "person", id = "staffId", name = "staffName"),
        @Binding(type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(type = "dictionary:supply_agreement_nature", id = "agreementNature", uuid = false, name = "agreementNatureName"),
        @Binding(type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName"),
        @Binding(type = "dictionary:supply_signing_type", id = "signingType", uuid = false, name = "signingTypeName"),
        @Binding(type = "dictionary:supply_commission_basis", id = "commissionBasis", uuid = false, name = "commissionBasisName")
    })
    public ResponseEntity<List<Map<String, Object>>> revisions(HttpServletRequest request, @PathVariable UUID id) {
        return response(agreements.revisions(context(request), id));
    }

    /** @param request 已认证请求 @param id 协议 UUID @param revisionNo 正整数版本号 @return 受控修订详情 */
    @GetMapping(PATH + "/{id}/revisions/{revisionNo}")
    @OperationBinding(id = "SupplyAgreement.list", reference = true, enforceDeclaredPermission = true)
    @RecordAuditNames(paths = {"header"})
    @ResponseReferenceNames({
        @Binding(path = "header", type = "organization", id = "companyId", name = "companyName"),
        @Binding(path = "header", type = "organization", id = "departmentId", name = "departmentName"),
        @Binding(path = "header", type = "person", id = "staffId", name = "staffName"),
        @Binding(path = "header", type = "accounting-group", id = "accountingGroupId", name = "accountingGroupName"),
        @Binding(path = "header", type = "dictionary:supply_agreement_nature", id = "agreementNature", uuid = false, name = "agreementNatureName"),
        @Binding(path = "header", type = "dictionary:supply_trade_type", id = "tradeType", uuid = false, name = "tradeTypeName"),
        @Binding(path = "header", type = "dictionary:supply_signing_type", id = "signingType", uuid = false, name = "signingTypeName"),
        @Binding(path = "header", type = "dictionary:supply_commission_basis", id = "commissionBasis", uuid = false, name = "commissionBasisName"),
        @Binding(path = "settlements", type = "dictionary:supply_settlement_timing", id = "timing", uuid = false, name = "timingName"),
        @Binding(path = "settlements", type = "dictionary:supply_payment_method", id = "paymentMethod", uuid = false, name = "paymentMethodName"),
        @Binding(path = "settlements", type = "dictionary:supply_due_date_basis", id = "dueDateBasis", uuid = false, name = "dueDateBasisName")
    })
    public ResponseEntity<ReadAgreementsUseCase.Revision> revision(HttpServletRequest request,
            @PathVariable UUID id, @PathVariable int revisionNo) {
        return response(agreements.revision(context(request), id, revisionNo));
    }

    /** @param request 已认证请求 @param id 协议 UUID @return 受控审批轮次 */
    @GetMapping(PATH + "/{id}/approvals")
    @OperationBinding(id = "SupplyAgreement.list", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<List<Map<String, Object>>> approvals(HttpServletRequest request, @PathVariable UUID id) {
        return response(agreements.approvals(context(request), id));
    }

    /** @param request 已认证请求 @param id 草稿 UUID @param version 最近一次读取的乐观版本 */
    @DeleteMapping(PATH + "/{id}")
    @OperationBinding(id = "SupplyAgreement.delete", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable UUID id, @RequestParam long version) {
        management.delete(context(request), id, version);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * 新建协议草稿；金额由服务端计算，幂等键由调用方提供且同一用户命令重试时保持不变。
     * @param request 已认证请求 @param draft 完整草稿内容 @return 新建协议标识及禁止缓存的 201 响应
     */
    @PostMapping(PATH)
    @OperationBinding(id = "SupplyAgreement.create", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, Object>> create(HttpServletRequest request,
            @RequestBody AgreementData.AgreementDraft draft) {
        UUID id = management.create(context(request), draft);
        return ResponseEntity.created(URI.create(PATH + "/" + id))
                .cacheControl(CacheControl.noStore()).body(Map.of("id", id.toString()));
    }

    /**
     * 整体替换工作修订内容。
     * @param request 已认证请求 @param id 协议 UUID @param version 最近一次读取的乐观版本
     * @param draft 完整草稿内容 @return 禁止缓存的 204 响应
     */
    @PutMapping(PATH + "/{id}")
    @OperationBinding(id = "SupplyAgreement.update", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> update(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam long version, @RequestBody AgreementData.AgreementDraft draft) {
        management.update(context(request), id, version, draft);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * 提交新建审批。冻结、审批轮次、流程启动和实例绑定在同一事务内完成。
     * @param request 已认证请求 @param id 协议 UUID @param body 最近一次读取的乐观版本
     * @param idempotencyKey 必填 UUID 幂等键，同一次用户命令重试时保持不变
     * @return 禁止缓存的 204 响应
     */
    @PostMapping(PATH + "/{id}:submit")
    @OperationBinding(id = "SupplyAgreement.submit", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> submit(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        management.submit(context(request), id, body.version(), requestId(idempotencyKey));
        return noContent();
    }

    /**
     * 以当前生效修订为依据发起变更或续期。
     * @param request 已认证请求 @param id 协议 UUID @param body 最近一次读取的乐观版本
     * @return 新变更草稿的修订标识
     */
    @PostMapping(PATH + "/{id}:change")
    @OperationBinding(id = "SupplyAgreement.change", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String, Object>> change(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        UUID revision = management.change(context(request), id, body.version());
        return response(Map.of("workingRevisionId", revision.toString()));
    }

    /**
     * 放弃未在审批中的变更草稿。
     * @param request 已认证请求 @param id 协议 UUID @param body 最近一次读取的乐观版本
     * @return 禁止缓存的 204 响应
     */
    @PostMapping(PATH + "/{id}:discard-change")
    @OperationBinding(id = "SupplyAgreement.discardChange", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> discardChange(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body) {
        management.discardChange(context(request), id, body.version());
        return noContent();
    }

    /**
     * 提交变更审批；变更原因随草稿保存。
     * @param request 已认证请求 @param id 协议 UUID @param body 最近一次读取的乐观版本
     * @param idempotencyKey 必填 UUID 幂等键，同一次用户命令重试时保持不变
     * @return 禁止缓存的 204 响应
     */
    @PostMapping(PATH + "/{id}:submit-change")
    @OperationBinding(id = "SupplyAgreement.submitChange", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> submitChange(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody VersionRequest body,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        management.submitChange(context(request), id, body.version(), requestId(idempotencyKey));
        return noContent();
    }

    /**
     * 提交终止审批；终止日期须在租户业务当日与当前生效修订失效日之间。
     * @param request 已认证请求 @param id 协议 UUID @param body 乐观版本、终止业务日期和原因
     * @param idempotencyKey 必填 UUID 幂等键，同一次用户命令重试时保持不变
     * @return 禁止缓存的 204 响应
     */
    @PostMapping(PATH + "/{id}:terminate")
    @OperationBinding(id = "SupplyAgreement.terminate", reference = true, enforceDeclaredPermission = true)
    public ResponseEntity<Void> terminate(HttpServletRequest request, @PathVariable UUID id,
            @RequestBody TerminateRequest body,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        management.terminate(context(request), id, body.version(), body.terminationDate(), body.reason(),
                requestId(idempotencyKey));
        return noContent();
    }

    /** @param error 稳定业务拒绝 @return 无敏感原文的错误体 */
    @ExceptionHandler(Rejection.class)
    public ResponseEntity<ProblemDetail> reject(Rejection error) {
        var result = problem(error.status(), error.getMessage());
        if (error instanceof AgreementRejection rejection) {
            if (rejection.field() != null) {
                result.getBody().setProperty("field", rejection.field());
            }
            if (rejection.detail() != null) {
                result.getBody().setProperty("detail", rejection.detail());
            }
        }
        return result;
    }

    /**
     * 审批契约字段缺失或类型不符。响应只包含字段路径，不包含业务原值。
     * @param error 数据契约校验失败 @return 稳定错误码及字段路径
     */
    @ExceptionHandler(DataContract.Violation.class)
    public ResponseEntity<ProblemDetail> violation(DataContract.Violation error) {
        var result = problem(400, "AGREEMENT_INVALID");
        result.getBody().setProperty("field", error.path());
        return result;
    }

    /** @return 无记录存在性及策略内部信息的权限拒绝 */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ProblemDetail> denied() {
        return problem(403, "AGREEMENT_ACCESS_DENIED");
    }

    private static VerifiedTenantContext context(HttpServletRequest request) {
        if (request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context) {
            return context;
        }
        throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /** @param value 幂等键请求头 @return 规范 UUID；缺失或格式不符时拒绝 */
    private static UUID requestId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", IDEMPOTENCY_KEY, "必须提供 UUID 格式的幂等键");
        }
    }

    /**
     * 只带乐观版本的命令体。
     *
     * @param version 详情读取的最新乐观锁版本，从零开始
     */
    record VersionRequest(long version) {
    }

    /**
     * 终止申请命令体。
     *
     * @param version 详情读取的最新乐观锁版本
     * @param terminationDate 申请终止业务日期，ISO 8601
     * @param reason 终止原因，必填，最多 500 字符
     */
    record TerminateRequest(long version, LocalDate terminationDate, String reason) {
    }

    private static ResponseEntity<ProblemDetail> problem(int status, String code) {
        var result = ProblemDetail.forStatus(status);
        result.setProperty("code", code);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(result);
    }
}
