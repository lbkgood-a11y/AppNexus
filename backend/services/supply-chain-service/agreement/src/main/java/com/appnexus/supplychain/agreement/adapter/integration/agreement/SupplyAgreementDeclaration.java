package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.*;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementManagement;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * SupplyAgreement 的唯一声明。三个菜单共享统一查询、草稿写入、草稿删除、下游引用，
 * 以及提交审批、变更和终止的权限；三种审批用途各声明一个工作流能力，终态由公共审批桥接回写。
 */
public final class SupplyAgreementDeclaration implements Provider, ObjectFieldRoutes.Provider {
    private static final ObjectFieldRoutes FIELD_ROUTES =
            ObjectFieldRoutes.load(SupplyAgreementDeclaration.class, "SupplyAgreement");
    /** 提交新建审批的工作流能力引用，租户按协议类型条件绑定流程。 */
    static final String CREATE_APPROVAL = "supplyAgreementApproval";
    /** 提交变更审批的工作流能力引用。 */
    static final String CHANGE_APPROVAL = "supplyAgreementChangeApproval";
    /** 提交终止审批的工作流能力引用。 */
    static final String TERMINATION_APPROVAL = "supplyAgreementTerminationApproval";
    /** 审批契约与条件绑定共用的协议类型字段。 */
    static final String AGREEMENT_TYPE = "agreementType";
    /** 支持行范围条件的全部操作。 */
    private static final Set<String> SCOPED = Set.of("list", "create", "update", "delete", "reference",
            "submit", "change", "discardChange", "submitChange", "terminate");
    /** 审批终态，三种用途一致。 */
    private static final Set<String> OUTCOMES = Set.of("APPROVED", "REJECTED", "WITHDRAWN");
    /** 三种用途共有的审批事实；协议编号为首字段，审批任务按该字段校验任务资格。 */
    private static final List<Field> COMMON = List.of(
            new Field("agreementNo", "协议编号", "Agreement number", "TEXT", "", true),
            new Field(AGREEMENT_TYPE, "协议类型", "Agreement type", "TEXT", "", false),
            new Field("currency", "协议币种", "Agreement currency", "TEXT", "", false),
            new Field("effectiveDate", "生效日期", "Effective date", "TEXT", "", false),
            new Field("expiryDate", "失效日期", "Expiry date", "TEXT", "", false));

    /** 审批工作台按原单读取授权后可展示的摘要字段。 */
    private static final Set<String> SUMMARY_FIELDS = Set.of(
            "agreementNo", AGREEMENT_TYPE, "counterpartyName", "currency", "effectiveDate", "expiryDate",
            "contractAmount", "changeReason", "terminationDate", "terminationReason", "lineDetails");

    private final Supplier<BusinessObjectRuntime> runtime;
    private final Supplier<ReadAgreementsUseCase> agreements;
    private final Supplier<TenantAccess> tenants;

    /**
     * 供不装配查询与成员目录的契约单元测试使用。
     *
     * @param runtime 审批运行端口的延迟提供者，避免声明与运行端口互相依赖形成装配环
     */
    public SupplyAgreementDeclaration(Supplier<BusinessObjectRuntime> runtime) {
        this(runtime, () -> null, () -> null);
    }

    /**
     * @param runtime 审批运行端口的延迟提供者，避免声明与运行端口互相依赖形成装配环
     * @param agreements 原单授权查询用例延迟提供者，供审批摘要按原读取权限与字段保护投影
     * @param tenants 可信租户成员目录延迟提供者
     */
    public SupplyAgreementDeclaration(Supplier<BusinessObjectRuntime> runtime,
                                      Supplier<ReadAgreementsUseCase> agreements,
                                      Supplier<TenantAccess> tenants) {
        this.runtime = Objects.requireNonNull(runtime);
        this.agreements = Objects.requireNonNull(agreements);
        this.tenants = Objects.requireNonNull(tenants);
    }

    /** {@inheritDoc} */
    @Override
    public BusinessObjectRuntime runtime() {
        return runtime.get();
    }

    /** {@inheritDoc} */
    @Override
    public Optional<ObjectFieldModel> fieldModel() {
        return Optional.of(FIELD_ROUTES.model());
    }

    /** {@inheritDoc} */
    @Override
    public ObjectFieldRoutes fieldRoutes() {
        return FIELD_ROUTES;
    }

    /** {@inheritDoc} */
    @Override
    public String approvalDocumentOperation() {
        return "SupplyAgreement.list";
    }

    /** {@inheritDoc} */
    @Override
    public Set<String> approvalSummaryFields() {
        return SUMMARY_FIELDS;
    }

    /** {@inheritDoc} */
    @Override
    public Set<String> approvalSummaryMarkdownFields() {
        return Set.of("lineDetails");
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, String> readApprovalSummary(Context context, String recordId, long version, Set<String> fields) {
        if (!SUMMARY_FIELDS.containsAll(fields)) {
            throw new Rejection(403, "BUSINESS_OBJECT_FIELD_UNDECLARED");
        }
        ReadAgreementsUseCase reader = agreements.get();
        TenantAccess access = tenants.get();
        if (reader == null || access == null) {
            return Map.of();
        }
        UUID actor = UUID.fromString(context.actorId());
        UUID tenant = UUID.fromString(context.tenantId());
        var member = access.available(actor).stream().filter(item -> tenant.equals(item.tenantId())).findFirst()
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        var trusted = new VerifiedTenantContext(actor, tenant, member.memberId(), 1,
                optionalId(context.personId()), optionalId(context.organizationId()));
        var detail = reader.detail(trusted, UUID.fromString(recordId));
        var header = detail.header();
        if (!(header.get("version") instanceof Number currentVersion) || currentVersion.longValue() != version) {
            return Map.of();
        }
        var revision = detail.working() != null ? detail.working() : detail.current();
        var revHeader = revision == null ? Map.<String, Object>of() : revision.header();
        var values = new LinkedHashMap<String, String>();
        for (String field : fields) {
            String value = switch (field) {
                case "agreementNo" -> stringValue(header.get("agreementNo"));
                case AGREEMENT_TYPE -> stringValue(header.get(AGREEMENT_TYPE));
                case "counterpartyName" -> stringValue(revHeader.get("counterpartyName"));
                case "currency" -> stringValue(revHeader.get("currency"));
                case "effectiveDate" -> stringValue(revHeader.get("effectiveDate"));
                case "expiryDate" -> stringValue(revHeader.get("expiryDate"));
                case "contractAmount" -> stringValue("PURCHASE".equals(header.get(AGREEMENT_TYPE))
                        ? revHeader.get("purchaseAmount") : revHeader.get("salesAmount"));
                case "changeReason" -> stringValue(revHeader.get("changeReason"));
                case "terminationDate" -> stringValue(header.get("terminationDate"));
                case "terminationReason" -> stringValue(header.get("terminationReason"));
                case "lineDetails" -> revision == null ? null : summaryLines(revision.lines());
                default -> throw new IllegalStateException("BUSINESS_OBJECT_FIELD_UNDECLARED");
            };
            if (value != null && !value.isBlank()) {
                values.put(field, value);
            }
        }
        return Map.copyOf(values);
    }

    /** {@inheritDoc} */
    @Override
    public Descriptor descriptor() {
        List<PageOperation> entries = List.of(
                pages("purchase-agreements", "采购协议", "Purchase agreements"),
                pages("sales-agreements", "销售协议", "Sales agreements"),
                pages("tripartite-agreements", "三方协议", "Tripartite agreements"))
                .stream().flatMap(Arrays::stream).toList();
        var list = DedicatedOperations.operation("SupplyAgreement", "list", "查询协议", "Read agreements",
                LIST_PERMISSION, entries.toArray(PageOperation[]::new));
        var create = DedicatedOperations.operation("SupplyAgreement", "create", "新建协议", "Create agreement",
                AgreementManagement.CREATE_PERMISSION, posts("POST", ""));
        var update = DedicatedOperations.operation("SupplyAgreement", "update", "保存协议草稿", "Save agreement draft",
                AgreementManagement.UPDATE_PERMISSION, posts("PUT", "/{id}"));
        var delete = DedicatedOperations.operation("SupplyAgreement", "delete", "删除协议草稿", "Delete agreement draft",
                AgreementManagement.DELETE_PERMISSION, posts("DELETE", "/{id}"));
        var reference = DedicatedOperations.operation("SupplyAgreement", "reference", "引用已生效协议",
                "Reference effective agreements", AgreementReferences.PERMISSION);
        var submitPages = posts("POST", "/{id}:submit");
        var submit = new Operation("submit", "提交协议审批", "Submit agreement for approval",
                AgreementManagement.SUBMIT_PERMISSION, "SupplyAgreement.submit", submitPages[0],
                aliases("SupplyAgreement.submit", submitPages),
                approval("submit", "提交协议审批", "Submit agreement for approval", CREATE_APPROVAL, "create",
                        "supply.agreement.approval", List.of(
                                new Field("contractAmount", "协议金额", "Agreement amount", "NUMBER", "", false))));
        var change = DedicatedOperations.operation("SupplyAgreement", "change", "发起协议变更", "Start agreement change",
                AgreementManagement.CHANGE_PERMISSION, posts("POST", "/{id}:change"));
        var discardChange = DedicatedOperations.operation("SupplyAgreement", "discardChange", "放弃协议变更",
                "Discard agreement change", AgreementManagement.CHANGE_PERMISSION, posts("POST", "/{id}:discard-change"));
        var submitChangePages = posts("POST", "/{id}:submit-change");
        var submitChange = new Operation("submitChange", "提交变更审批", "Submit change for approval",
                AgreementManagement.CHANGE_PERMISSION, "SupplyAgreement.submitChange", submitChangePages[0],
                aliases("SupplyAgreement.submitChange", submitChangePages),
                approval("submitChange", "提交变更审批", "Submit change for approval", CHANGE_APPROVAL, "change",
                        "supply.agreement.change", List.of(
                                new Field("contractAmount", "协议金额", "Agreement amount", "NUMBER", "", false),
                                new Field("revisionNo", "目标版本号", "Target revision number", "NUMBER", "", false),
                                new Field("changeReason", "变更原因", "Change reason", "TEXT", "", false))));
        var terminatePages = posts("POST", "/{id}:terminate");
        var terminate = new Operation("terminate", "提交终止审批", "Submit termination for approval",
                AgreementManagement.TERMINATE_PERMISSION, "SupplyAgreement.terminate", terminatePages[0],
                aliases("SupplyAgreement.terminate", terminatePages),
                approval("terminate", "提交终止审批", "Submit termination for approval", TERMINATION_APPROVAL,
                        "termination", "supply.agreement.termination", List.of(
                                new Field("terminationDate", "终止日期", "Termination date", "TEXT", "", true),
                                new Field("terminationReason", "终止原因", "Termination reason", "TEXT", "", true))));
        var expire = new Operation("expire", "协议到期扫描", "Expire overdue agreements",
                ExpireAgreementsUseCase.AUTHORITY, ExpireAgreementsUseCase.OPERATION, null, List.of(),
                new InteractionContract(ExpireAgreementsUseCase.OPERATION, 1, "SupplyAgreement", "expire",
                        "协议到期扫描", "Expire overdue agreements", InteractionContract.Trigger.SCHEDULE, List.of()));
        // 审批事实字段必须同时登记为数据资源字段，否则统一字段投影会丢弃它们；只开放只读限制。
        var fields = List.of(
                sensitive("contractAmount", "协议金额", "Agreement amount"),
                sensitive("commissionRate", "佣金比例", "Commission rate"),
                sensitive("commissionPartyId", "付佣客户", "Commission customer"),
                plain("agreementNo", "协议编号", "Agreement number"),
                plain(AGREEMENT_TYPE, "协议类型", "Agreement type"),
                plain("currency", "协议币种", "Agreement currency"),
                plain("effectiveDate", "生效日期", "Effective date"),
                plain("expiryDate", "失效日期", "Expiry date"),
                plain("revisionNo", "目标版本号", "Target revision number"),
                plain("changeReason", "变更原因", "Change reason"),
                plain("terminationDate", "终止日期", "Termination date"),
                plain("terminationReason", "终止原因", "Termination reason"));
        var resource = new DataResource(RESOURCE, "", "供应链协议", "Supply chain agreement", fields);
        var access = new DataAccess("TENANT", List.of(resource), Map.of(
                "list", Set.of("ALL", "RULES"), "create", Set.of("ALL", "RULES"),
                "update", Set.of("ALL", "RULES"), "delete", Set.of("ALL", "RULES"),
                "reference", Set.of("ALL", "RULES"), "submit", Set.of("ALL", "RULES"),
                "change", Set.of("ALL", "RULES"), "discardChange", Set.of("ALL", "RULES"),
                "submitChange", Set.of("ALL", "RULES"), "terminate", Set.of("ALL", "RULES")), List.of(
                dimension("companyId", "法人组织", "Legal entity", "UUID", "ORGANIZATION"),
                dimension("departmentId", "业务部门", "Department", "UUID", "ORGANIZATION"),
                dimension("staffId", "业务员", "Staff member", "UUID", "TEXT"),
                dimension(AGREEMENT_TYPE, "协议类型", "Agreement type", "TEXT", "TEXT"),
                new DataDimension("createdBy", "创建账号", "Created by", "UUID", Set.of("EQ"),
                        "ACCOUNT", "", Set.of("list", "update", "delete", "submit"), Set.of("CURRENT_ACCOUNT"))));
        return new Descriptor("SupplyAgreement", "供应链协议", "Supply chain agreement", "supply-chain-agreement",
                4, Category.TRANSACTION,
                List.of(new Field(AGREEMENT_TYPE, "协议类型", "Agreement type", "TEXT", "", false)),
                List.of(list, create, update, delete, reference, submit, change, discardChange, submitChange,
                        terminate, expire),
                access, List.of(new CodingField("agreementNo", "create", 64)));
    }

    private static String summaryLines(List<Map<String, Object>> lines) {
        var table = new StringBuilder("| # | 商品 / Product | 单位 / Unit | 数量 / Qty | 备注 / Notes |\n| --- | --- | --- | ---: | --- |");
        int index = 0;
        for (var line : lines) {
            table.append("\n| ").append(++index).append(" | ")
                    .append(markdownCell(stringValue(line.get("productName"))))
                    .append(" | ").append(markdownCell(stringValue(line.get("unitName"))))
                    .append(" | ").append(markdownCell(stringValue(line.get("quantity"))))
                    .append(" | ").append(markdownCell(stringValue(line.get("remark")))).append(" |");
        }
        return table.toString();
    }

    private static String markdownCell(String value) {
        if (value == null) {
            return "";
        }
        var escaped = new StringBuilder();
        value.codePoints().forEach(code -> {
            if (Character.isISOControl(code)) {
                escaped.append(' ');
            } else if (code < 128 && !Character.isLetterOrDigit(code) && code != ' ') {
                escaped.append("&#").append(code).append(';');
            } else {
                escaped.appendCodePoint(code);
            }
        });
        return escaped.toString();
    }

    private static String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private static UUID optionalId(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    /**
     * 组装发起审批操作的唯一交互声明。审批按业务部门路由，因此不使用仅账号审批。
     *
     * @param code 操作编码 @param nameZh 中文名称 @param nameEn 英文名称
     * @param reference 工作流能力引用 @param purpose 审批用途 @param dataContract 审批数据契约编码
     * @param extra 本用途特有的审批字段
     * @return 带工作流能力的交互声明
     */
    private static InteractionContract approval(String code, String nameZh, String nameEn, String reference,
                                                String purpose, String dataContract, List<Field> extra) {
        String id = "SupplyAgreement." + code;
        var capability = new InteractionContract.Capability(InteractionContract.Service.WORKFLOW,
                InteractionContract.Completion.CALLBACK, reference, purpose,
                Stream.concat(COMMON.stream(), extra.stream()).toList(), OUTCOMES, dataContract, 1);
        return new InteractionContract(id, 1, "SupplyAgreement", code, nameZh, nameEn,
                InteractionContract.Trigger.USER_ACTION, List.of(capability));
    }

    /** 同一操作在另外两个菜单页面的真实入口别名。 */
    private static List<OperationAlias> aliases(String id, PageOperation[] pages) {
        return List.of(new OperationAlias(id + "@entry1", pages[1]), new OperationAlias(id + "@entry2", pages[2]));
    }

    private static PageOperation[] pages(String route, String zh, String en) {
        return List.of("", "/{id}", "/{id}/revisions", "/{id}/revisions/{revisionNo}", "/{id}/approvals")
                .stream().map(suffix -> entry(route, zh, en, "GET", suffix))
                .toArray(PageOperation[]::new);
    }

    /** 三个菜单页面对同一写入路径各登记一条入口。 */
    private static PageOperation[] posts(String method, String suffix) {
        return new PageOperation[] {
                entry("purchase-agreements", "采购协议", "Purchase agreements", method, suffix),
                entry("sales-agreements", "销售协议", "Sales agreements", method, suffix),
                entry("tripartite-agreements", "三方协议", "Tripartite agreements", method, suffix)};
    }

    private static PageOperation entry(String route, String zh, String en, String method, String suffix) {
        String key = "supply-chain/" + route;
        return new PageOperation(key, "/" + key, zh, en, method, PATH + suffix);
    }

    private static DataField sensitive(String field, String zh, String en) {
        return new DataField(field, zh, en, "TEXT", Set.of("READ_ONLY", "HIDDEN"));
    }

    /** 非敏感审批事实字段；只声明已接通的只读限制，不提供脱敏或隐藏。 */
    private static DataField plain(String field, String zh, String en) {
        return new DataField(field, zh, en, "TEXT", Set.of("READ_ONLY"));
    }

    private static DataDimension dimension(String field, String zh, String en, String type, String source) {
        return new DataDimension(field, zh, en, type, Set.of("EQ", "IN"), source, "", SCOPED, Set.of());
    }
}
