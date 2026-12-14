package com.appnexus.supplychain.agreement.application.agreement;

import static com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjectExecution;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.AgreementDraft;
import com.appnexus.supplychain.agreement.api.agreement.AgreementManagement;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementLifecycle.ApprovalStart;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 协议管理写入口。每次写入均重新解析当前主体的操作计划，
 * 草稿校验、提交校验、金额计算和流程启动都在持久化事务内、持有协议锁时执行。
 */
public final class AgreementManagementService implements AgreementManagement {
    /** 唯一对象类型，作为公共执行入口的对象标识。 */
    static final String OBJECT = "SupplyAgreement";
    /** 租户未配置可用流程绑定时统一返回的稳定错误码。 */
    private static final String APPROVAL_REQUIRED = "AGREEMENT_APPROVAL_REQUIRED";
    /** 流程绑定、对象启停和入口控制类失败，对调用方统一表示为没有可用审批流程。 */
    private static final Set<String> BINDING_FAILURES = Set.of(
            "BUSINESS_OBJECT_FLOW_NOT_BOUND", "BUSINESS_OBJECT_FLOW_NOT_MATCHED",
            "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT", "BUSINESS_OBJECT_CONTRACT_CHANGED",
            "BUSINESS_OBJECT_TYPE_DISABLED", "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");

    private final AccessPlanning planning;
    private final AgreementDraftWriter writer;
    private final AgreementDraftDeletion drafts;
    private final AgreementDraftPreparation preparation;
    private final AgreementLifecycle lifecycle;
    private final AgreementSubmissionValidator validator;
    private final AgreementBusinessClock clock;
    private final Supplier<BusinessObjectExecution> execution;

    /**
     * @param planning 统一访问计划
     * @param writer 草稿写入端口
     * @param drafts 草稿删除端口
     * @param preparation 草稿校验与金额计算
     * @param lifecycle 提交、变更与终止端口
     * @param validator 提交审批前的复核
     * @param clock 租户业务日期
     * @param execution 延迟解析的公共对象执行入口，避免与流程引擎形成装配环
     */
    public AgreementManagementService(AccessPlanning planning, AgreementDraftWriter writer,
                                      AgreementDraftDeletion drafts, AgreementDraftPreparation preparation,
                                      AgreementLifecycle lifecycle, AgreementSubmissionValidator validator,
                                      AgreementBusinessClock clock, Supplier<BusinessObjectExecution> execution) {
        this.planning = planning;
        this.writer = writer;
        this.drafts = drafts;
        this.preparation = preparation;
        this.lifecycle = lifecycle;
        this.validator = validator;
        this.clock = clock;
        this.execution = execution;
    }

    /** {@inheritDoc} */
    @Override
    public void delete(VerifiedTenantContext context, UUID id, long version) {
        requireVersion(version);
        var plan = plan(context, DELETE_PERMISSION);
        drafts.remove(plan, id, version, aggregate -> {
            try {
                aggregate.requireDeletable(version);
            } catch (Agreement.Conflict invalid) {
                throw new Rejection(409, invalid.code());
            }
            // 删除整个草稿会移除受保护字段，必须和逐字段写入一样尊重限制。
            if (!plan.fields().isEmpty()) {
                throw new Rejection(403, "DATA_FIELD_WRITE_DENIED");
            }
        });
    }

    /** {@inheritDoc} */
    @Override
    public UUID create(VerifiedTenantContext context, AgreementDraft draft) {
        var plan = plan(context, CREATE_PERMISSION);
        return writer.create(plan, draft, locked -> preparation.prepare(context, plan, locked, draft));
    }

    /** {@inheritDoc} */
    @Override
    public void update(VerifiedTenantContext context, UUID id, long version, AgreementDraft draft) {
        requireVersion(version);
        var plan = plan(context, UPDATE_PERMISSION);
        writer.replace(plan, id, version, draft, locked -> preparation.prepare(context, plan, locked, draft));
    }

    /** {@inheritDoc} */
    @Override
    public void submit(VerifiedTenantContext context, UUID id, long version, UUID requestId) {
        requireVersion(version);
        requireRequestId(requestId);
        var plan = plan(context, SUBMIT_PERMISSION);
        lifecycle.submit(plan, id, version, Agreement.Action.CREATE, requestId,
                submission -> validator.validate(context, submission), start(context, id, requestId));
    }

    /** {@inheritDoc} */
    @Override
    public UUID change(VerifiedTenantContext context, UUID id, long version) {
        requireVersion(version);
        return lifecycle.startChange(plan(context, CHANGE_PERMISSION), id, version);
    }

    /** {@inheritDoc} */
    @Override
    public void discardChange(VerifiedTenantContext context, UUID id, long version) {
        requireVersion(version);
        lifecycle.discardChange(plan(context, CHANGE_PERMISSION), id, version);
    }

    /** {@inheritDoc} */
    @Override
    public void submitChange(VerifiedTenantContext context, UUID id, long version, UUID requestId) {
        requireVersion(version);
        requireRequestId(requestId);
        var plan = plan(context, CHANGE_PERMISSION);
        lifecycle.submit(plan, id, version, Agreement.Action.CHANGE, requestId,
                submission -> validator.validate(context, submission), start(context, id, requestId));
    }

    /** {@inheritDoc} */
    @Override
    public void terminate(VerifiedTenantContext context, UUID id, long version, LocalDate terminationDate,
                          String reason, UUID requestId) {
        requireVersion(version);
        requireRequestId(requestId);
        var plan = plan(context, TERMINATE_PERMISSION);
        // 申请终止前头记录没有终止信息，受限账号提交任一终止字段即拒绝。
        requireWritable(plan, "terminationDate", terminationDate);
        requireWritable(plan, "terminationReason", reason);
        if (terminationDate == null) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", "terminationDate", "终止日期必填");
        }
        if (reason == null || reason.isBlank() || reason.codePointCount(0, reason.length()) > 500) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", "terminationReason", "终止原因必填且不得超过 500 字符");
        }
        lifecycle.terminate(plan, id, version, terminationDate, reason, requestId, clock,
                start(context, id, requestId));
    }

    /**
     * 启动流程实例。公共执行入口在同一事务内读取冻结记录、解析租户绑定并启动实例；
     * 幂等键同时作为公共解析和流程启动的请求标识，重试不会产生第二个实例。
     */
    private ApprovalStart start(VerifiedTenantContext context, UUID id, UUID requestId) {
        return (operationCode, basisVersion) -> {
            try {
                var result = execution.get().execute(
                        new Context(context.tenantId().toString(), context.accountId().toString(), requestId.toString()),
                        new BusinessObjectExecution.Request(OBJECT, id.toString(), operationCode,
                                OBJECT + "." + operationCode, basisVersion));
                if (!(result.output().get("instanceId") instanceof String instance) || instance.isBlank()) {
                    throw new Rejection(409, APPROVAL_REQUIRED);
                }
                return instance;
            } catch (Rejection rejection) {
                if (BINDING_FAILURES.contains(rejection.getMessage())) {
                    throw new Rejection(409, APPROVAL_REQUIRED);
                }
                throw rejection;
            }
        };
    }

    private static void requireWritable(AccessPlan plan, String field, Object submitted) {
        if (plan.fields().containsKey(field) && submitted != null) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", field, "该字段受字段保护限制，不可提交");
        }
    }

    private static void requireVersion(long version) {
        if (version < 0) {
            throw new Rejection(400, "AGREEMENT_INVALID");
        }
    }

    private static void requireRequestId(UUID requestId) {
        if (requestId == null) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", "Idempotency-Key", "提交审批必须提供 UUID 幂等键");
        }
    }

    private AccessPlan plan(VerifiedTenantContext context, String permission) {
        if (context == null) {
            throw new Rejection(403, "AGREEMENT_ACCESS_DENIED");
        }
        return planning.plan(new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId()), permission, RESOURCE);
    }
}
