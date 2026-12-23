package com.appnexus.supplychain.project.adapter.integration.project;

import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.LIST_PERMISSION;
import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.PATH;
import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.Category;
import com.appnexus.contracts.businessobject.BusinessObjects.CodingField;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.DataAccess;
import com.appnexus.contracts.businessobject.BusinessObjects.DataDimension;
import com.appnexus.contracts.businessobject.BusinessObjects.DataField;
import com.appnexus.contracts.businessobject.BusinessObjects.DataResource;
import com.appnexus.contracts.businessobject.BusinessObjects.Descriptor;
import com.appnexus.contracts.businessobject.BusinessObjects.Field;
import com.appnexus.contracts.businessobject.BusinessObjects.Operation;
import com.appnexus.contracts.businessobject.BusinessObjects.OperationAlias;
import com.appnexus.contracts.businessobject.BusinessObjects.PageOperation;
import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ExpireProjectsUseCase;
import com.appnexus.supplychain.project.api.project.ProjectReferences;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase;
import com.appnexus.supplychain.project.api.project.TradeProjectManagement;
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
 * {@code TradeProject} 业务对象唯一声明（L3 可配置业务对象）。
 *
 * <p>同时实现 {@link Provider} 与 {@link ObjectFieldRoutes.Provider}，
 * 通过同包 {@code TradeProject.fields.xml} 注册全部 5 张 {@code prj_} 物理表列、派生展示名及端点路由白名单。
 * 以销定购与以购定销两个菜单通过 {@link OperationAlias} 共享本对象及操作。</p>
 */
public final class TradeProjectDeclaration implements Provider, ObjectFieldRoutes.Provider {
    private static final ObjectFieldRoutes FIELD_ROUTES =
            ObjectFieldRoutes.load(TradeProjectDeclaration.class, "TradeProject");
    static final String CREATE_APPROVAL = "tradeProjectApproval";
    static final String CHANGE_APPROVAL = "tradeProjectChangeApproval";
    static final String TERMINATION_APPROVAL = "tradeProjectTerminationApproval";

    private static final Set<String> SCOPED = Set.of(
            "list", "create", "update", "delete", "copyPurLines", "reference",
            "submit", "change", "discardChange", "submitChange", "terminate", "complete", "reopen");
    private static final Set<String> OUTCOMES = Set.of("APPROVED", "REJECTED", "WITHDRAWN");
    private static final List<Field> COMMON = List.of(
            new Field("projectNo", "项目编号", "Project number", "TEXT", "", true),
            new Field("projectKind", "项目形态", "Project kind", "TEXT", "", false),
            new Field("tradeType", "贸易类型", "Trade type", "TEXT", "", false),
            new Field("currency", "项目币种", "Project currency", "TEXT", "", false),
            new Field("effectiveDate", "生效日期", "Effective date", "TEXT", "", false),
            new Field("expiryDate", "失效日期", "Expiry date", "TEXT", "", false));
    private static final Set<String> SUMMARY_FIELDS = Set.of(
            "projectNo", "projectKind", "projectName", "tradeType", "currency",
            "effectiveDate", "expiryDate", "purchaseAmount", "salesAmount",
            "changeReason", "terminationDate", "terminationReason");

    private final Supplier<BusinessObjectRuntime> runtime;
    private final Supplier<ReadTradeProjectsUseCase> reader;
    private final Supplier<TenantAccess> tenants;

    /** 供不装配查询与成员目录的契约单元测试使用。 */
    public TradeProjectDeclaration(Supplier<BusinessObjectRuntime> runtime) {
        this(runtime, () -> null, () -> null);
    }

    /**
     * @param runtime 审批运行端口延迟提供者
     * @param reader 原单查询用例延迟提供者
     * @param tenants 租户成员目录延迟提供者
     */
    public TradeProjectDeclaration(Supplier<BusinessObjectRuntime> runtime,
                                   Supplier<ReadTradeProjectsUseCase> reader,
                                   Supplier<TenantAccess> tenants) {
        this.runtime = Objects.requireNonNull(runtime);
        this.reader = Objects.requireNonNull(reader);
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
        return "TradeProject.list";
    }

    /** {@inheritDoc} */
    @Override
    public Set<String> approvalSummaryFields() {
        return SUMMARY_FIELDS;
    }

    /** {@inheritDoc} */
    @Override
    public Map<String, String> readApprovalSummary(Context context, String recordId, long version, Set<String> fields) {
        if (!SUMMARY_FIELDS.containsAll(fields)) {
            throw new Rejection(403, "BUSINESS_OBJECT_FIELD_UNDECLARED");
        }
        ReadTradeProjectsUseCase query = reader.get();
        TenantAccess access = tenants.get();
        if (query == null || access == null) {
            return Map.of();
        }
        UUID actor = UUID.fromString(context.actorId());
        UUID tenant = UUID.fromString(context.tenantId());
        var member = access.available(actor).stream().filter(item -> tenant.equals(item.tenantId())).findFirst()
                .orElseThrow(() -> new Rejection(403, "BUSINESS_OBJECT_ACCESS_DENIED"));
        var trusted = new VerifiedTenantContext(actor, tenant, member.memberId(), 1,
                optionalId(context.personId()), optionalId(context.organizationId()));
        var detail = query.detail(trusted, UUID.fromString(recordId));
        var header = detail.header();
        if (!(header.get("version") instanceof Number currentVersion) || currentVersion.longValue() != version) {
            return Map.of();
        }
        var rev = detail.working() != null ? detail.working() : detail.current();
        var revHeader = rev == null ? Map.<String, Object>of() : rev.header();
        var values = new LinkedHashMap<String, String>();
        for (String field : fields) {
            String val = switch (field) {
                case "projectNo" -> text(header.get("projectNo"));
                case "projectKind" -> text(header.get("projectKind"));
                case "projectName" -> text(revHeader.get("projectName"));
                case "tradeType" -> text(revHeader.get("tradeType"));
                case "currency" -> text(revHeader.get("currency"));
                case "effectiveDate" -> text(revHeader.get("effectiveDate"));
                case "expiryDate" -> text(revHeader.get("expiryDate"));
                case "purchaseAmount" -> text(revHeader.get("purchaseAmount"));
                case "salesAmount" -> text(revHeader.get("salesAmount"));
                case "changeReason" -> text(revHeader.get("changeReason"));
                case "terminationDate" -> text(header.get("terminationDate"));
                case "terminationReason" -> text(header.get("terminationReason"));
                default -> throw new IllegalStateException("BUSINESS_OBJECT_FIELD_UNDECLARED");
            };
            if (val != null && !val.isBlank()) {
                values.put(field, val);
            }
        }
        return Map.copyOf(values);
    }

    /** {@inheritDoc} */
    @Override
    public Descriptor descriptor() {
        List<PageOperation> listEntries = Stream.of(
                pages("projects-sale-for-buy", "以销定购项目", "Sale-for-buy projects"),
                pages("projects-buy-for-sale", "以购定销项目", "Buy-for-sale projects"))
                .flatMap(Arrays::stream).toList();
        var list = DedicatedOperations.operation("TradeProject", "list", "查询项目", "Read projects",
                LIST_PERMISSION, listEntries.toArray(PageOperation[]::new));
        var create = DedicatedOperations.operation("TradeProject", "create", "新建项目", "Create project",
                TradeProjectManagement.CREATE_PERMISSION, posts("POST", ""));
        var update = DedicatedOperations.operation("TradeProject", "update", "保存项目草稿", "Save project draft",
                TradeProjectManagement.UPDATE_PERMISSION, posts("PUT", "/{id}"));
        var delete = DedicatedOperations.operation("TradeProject", "delete", "删除项目草稿", "Delete project draft",
                TradeProjectManagement.DELETE_PERMISSION, posts("DELETE", "/{id}"));
        var copyPurLines = DedicatedOperations.operation("TradeProject", "copyPurLines",
                "采购明细复制到销售", "Copy purchase lines to sales",
                TradeProjectManagement.UPDATE_PERMISSION, posts("POST", "/{id}:copy-pur-lines"));
        var reference = DedicatedOperations.operation("TradeProject", "reference",
                "引用已生效项目", "Reference effective projects", ProjectReferences.PERMISSION);
        var submitPages = posts("POST", "/{id}:submit");
        var submit = new Operation("submit", "提交项目审批", "Submit project for approval",
                TradeProjectManagement.SUBMIT_PERMISSION, "TradeProject.submit", submitPages[0],
                aliases("TradeProject.submit", submitPages),
                approval("submit", "提交项目审批", "Submit project for approval", CREATE_APPROVAL, "create",
                        "supply.project.approval", List.of(
                                new Field("purchaseAmount", "采购总额", "Purchase amount", "NUMBER", "", false),
                                new Field("salesAmount", "销售总额", "Sales amount", "NUMBER", "", false))));
        var change = DedicatedOperations.operation("TradeProject", "change", "发起项目变更", "Start project change",
                TradeProjectManagement.CHANGE_PERMISSION, posts("POST", "/{id}:change"));
        var discardChange = DedicatedOperations.operation("TradeProject", "discardChange",
                "放弃项目变更", "Discard project change",
                TradeProjectManagement.CHANGE_PERMISSION, posts("POST", "/{id}:discard-change"));
        var submitChangePages = posts("POST", "/{id}:submit-change");
        var submitChange = new Operation("submitChange", "提交变更审批", "Submit project change",
                TradeProjectManagement.CHANGE_PERMISSION, "TradeProject.submitChange", submitChangePages[0],
                aliases("TradeProject.submitChange", submitChangePages),
                approval("submitChange", "提交变更审批", "Submit project change", CHANGE_APPROVAL, "change",
                        "supply.project.change", List.of(
                                new Field("purchaseAmount", "采购总额", "Purchase amount", "NUMBER", "", false),
                                new Field("salesAmount", "销售总额", "Sales amount", "NUMBER", "", false),
                                new Field("revisionNo", "目标版本号", "Target revision number", "NUMBER", "", false),
                                new Field("changeReason", "变更原因", "Change reason", "TEXT", "", false))));
        var terminatePages = posts("POST", "/{id}:terminate");
        var terminate = new Operation("terminate", "提交终止审批", "Submit project termination",
                TradeProjectManagement.TERMINATE_PERMISSION, "TradeProject.terminate", terminatePages[0],
                aliases("TradeProject.terminate", terminatePages),
                approval("terminate", "提交终止审批", "Submit project termination", TERMINATION_APPROVAL,
                        "termination", "supply.project.termination", List.of(
                                new Field("terminationDate", "终止日期", "Termination date", "TEXT", "", true),
                                new Field("terminationReason", "终止原因", "Termination reason", "TEXT", "", true))));
        var complete = DedicatedOperations.operation("TradeProject", "complete", "完结项目", "Complete project",
                TradeProjectManagement.COMPLETE_PERMISSION, posts("POST", "/{id}:complete"));
        var reopen = DedicatedOperations.operation("TradeProject", "reopen", "重开项目", "Reopen project",
                TradeProjectManagement.COMPLETE_PERMISSION, posts("POST", "/{id}:reopen"));
        var expire = new Operation("expire", "项目到期扫描", "Expire overdue projects",
                ExpireProjectsUseCase.AUTHORITY, ExpireProjectsUseCase.OPERATION, null, List.of(),
                new InteractionContract(ExpireProjectsUseCase.OPERATION, 1, "TradeProject", "expire",
                        "项目到期扫描", "Expire overdue projects", InteractionContract.Trigger.SCHEDULE, List.of()));

        var fields = List.of(
                sensitive("purchaseAmount", "采购原币总额", "Purchase amount"),
                sensitive("purchaseLocalAmount", "采购本币总额", "Purchase local amount"),
                sensitive("purchaseReport1Amount", "采购报告币1总额", "Purchase report1 amount"),
                sensitive("purchaseReport2Amount", "采购报告币2总额", "Purchase report2 amount"),
                sensitive("salesAmount", "销售原币总额", "Sales amount"),
                sensitive("salesLocalAmount", "销售本币总额", "Sales local amount"),
                sensitive("salesReport1Amount", "销售报告币1总额", "Sales report1 amount"),
                sensitive("salesReport2Amount", "销售报告币2总额", "Sales report2 amount"),
                sensitive("brightCmsRate", "明佣比例", "Bright commission rate"),
                sensitive("brightCmsAmt", "明佣金额", "Bright commission amount"),
                sensitive("darkCmsRate", "暗佣比例", "Dark commission rate"),
                sensitive("darkCmsAmt", "暗佣金额", "Dark commission amount"),
                sensitive("fobAmt", "FOB 预估金额", "FOB estimate amount"),
                sensitive("cifAmt", "CIF 预估金额", "CIF estimate amount"),
                plain("projectNo", "项目编号", "Project number"),
                plain("projectKind", "项目形态", "Project kind"),
                plain("tradeType", "贸易类型", "Trade type"),
                plain("currency", "项目币种", "Project currency"),
                plain("effectiveDate", "生效日期", "Effective date"),
                plain("expiryDate", "失效日期", "Expiry date"),
                plain("revisionNo", "目标版本号", "Target revision number"),
                plain("changeReason", "变更原因", "Change reason"),
                plain("terminationDate", "终止日期", "Termination date"),
                plain("terminationReason", "终止原因", "Termination reason"));
        var resource = new DataResource(RESOURCE, "", "业务项目", "Trade project", fields);
        var scopeModes = Set.of("ALL", "RULES");
        var scopeByOp = Map.ofEntries(
                Map.entry("list", scopeModes),
                Map.entry("create", scopeModes),
                Map.entry("update", scopeModes),
                Map.entry("delete", scopeModes),
                Map.entry("copyPurLines", scopeModes),
                Map.entry("reference", scopeModes),
                Map.entry("submit", scopeModes),
                Map.entry("change", scopeModes),
                Map.entry("discardChange", scopeModes),
                Map.entry("submitChange", scopeModes),
                Map.entry("terminate", scopeModes),
                Map.entry("complete", scopeModes),
                Map.entry("reopen", scopeModes));
        var access = new DataAccess("TENANT", List.of(resource), scopeByOp, List.of(
                dimension("companyId", "法人组织", "Legal entity", "UUID", "ORGANIZATION"),
                dimension("departmentId", "业务部门", "Department", "UUID", "ORGANIZATION"),
                dimension("staffId", "业务员", "Staff member", "UUID", "TEXT"),
                dimension("projectKind", "项目形态", "Project kind", "TEXT", "TEXT"),
                new DataDimension("tradeType", "贸易类型", "Trade type", "TEXT", Set.of("EQ", "IN"),
                        "DICTIONARY", "supply_trade_type", SCOPED, Set.of()),
                new DataDimension("createdBy", "创建账号", "Created by", "UUID", Set.of("EQ"),
                        "ACCOUNT", "", Set.of("list", "update", "delete", "submit"), Set.of("CURRENT_ACCOUNT"))));
        return new Descriptor("TradeProject", "业务项目", "Trade project", "supply-chain-project",
                1, Category.TRANSACTION,
                List.of(new Field("projectKind", "项目形态", "Project kind", "TEXT", "", false)),
                List.of(list, create, update, delete, copyPurLines, reference, submit, change,
                        discardChange, submitChange, terminate, complete, reopen, expire),
                access, List.of(new CodingField("projectNo", "create", 64)));
    }

    private static InteractionContract approval(String code, String nameZh, String nameEn, String reference,
                                                String purpose, String dataContract, List<Field> extra) {
        String id = "TradeProject." + code;
        var capability = new InteractionContract.Capability(InteractionContract.Service.WORKFLOW,
                InteractionContract.Completion.CALLBACK, reference, purpose,
                Stream.concat(COMMON.stream(), extra.stream()).toList(), OUTCOMES, dataContract, 1);
        return new InteractionContract(id, 1, "TradeProject", code, nameZh, nameEn,
                InteractionContract.Trigger.USER_ACTION, List.of(capability));
    }

    private static List<OperationAlias> aliases(String id, PageOperation[] pages) {
        return List.of(new OperationAlias(id + "@entry1", pages[1]));
    }

    private static PageOperation[] pages(String route, String zh, String en) {
        return List.of("", "/{id}", "/{id}/revisions", "/{id}/revisions/{revisionNo}", "/{id}/approvals")
                .stream().map(suffix -> entry(route, zh, en, "GET", suffix))
                .toArray(PageOperation[]::new);
    }

    private static PageOperation[] posts(String method, String suffix) {
        return new PageOperation[] {
                entry("projects-sale-for-buy", "以销定购项目", "Sale-for-buy projects", method, suffix),
                entry("projects-buy-for-sale", "以购定销项目", "Buy-for-sale projects", method, suffix)};
    }

    private static PageOperation entry(String route, String zh, String en, String method, String suffix) {
        String key = "supply-chain/" + route;
        return new PageOperation(key, "/" + key, zh, en, method, PATH + suffix);
    }

    private static DataField sensitive(String field, String zh, String en) {
        return new DataField(field, zh, en, "TEXT", Set.of("READ_ONLY", "HIDDEN"));
    }

    private static DataField plain(String field, String zh, String en) {
        return new DataField(field, zh, en, "TEXT", Set.of("READ_ONLY"));
    }

    private static DataDimension dimension(String field, String zh, String en, String type, String source) {
        return new DataDimension(field, zh, en, type, Set.of("EQ", "IN"), source, "", SCOPED, Set.of());
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static UUID optionalId(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }
}
