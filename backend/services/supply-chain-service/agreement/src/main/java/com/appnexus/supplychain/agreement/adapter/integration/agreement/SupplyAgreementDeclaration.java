package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.*;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import com.appnexus.supplychain.agreement.api.agreement.AgreementManagement;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * SupplyAgreement 的唯一声明。三个菜单共享统一查询、草稿写入、草稿删除、下游引用，
 * 以及提交审批、变更和终止的权限；三种审批用途各声明一个工作流能力，终态由公共审批桥接回写。
 */
public final class SupplyAgreementDeclaration implements ObjectFieldRoutes.Provider {
    /** 由同包内置 XML 加载的全量物理列、操作读写上限与 HTTP 端点字段路由。 */
    private static final ObjectFieldRoutes FIELD_ROUTES = ObjectFieldRoutes.load(
            SupplyAgreementDeclaration.class, "SupplyAgreement");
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

    private final Supplier<BusinessObjectRuntime> runtime;

    /**
     * @param runtime 审批运行端口的延迟提供者，避免声明与运行端口互相依赖形成装配环
     */
    public SupplyAgreementDeclaration(Supplier<BusinessObjectRuntime> runtime) {
        this.runtime = runtime;
    }

    /** {@inheritDoc} */
    @Override
    public ObjectFieldRoutes fieldRoutes() {
        return FIELD_ROUTES;
    }

    /** {@inheritDoc} */
    @Override
    public BusinessObjectRuntime runtime() {
        return runtime.get();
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
                        terminate),
                access, List.of(new CodingField("agreementNo", "create", 64)));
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
