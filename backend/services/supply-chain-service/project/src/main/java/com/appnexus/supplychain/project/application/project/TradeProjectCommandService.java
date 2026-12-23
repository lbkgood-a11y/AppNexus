package com.appnexus.supplychain.project.application.project;

import static com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.RESOURCE;

import com.appnexus.contracts.businessobject.BusinessObjectExecution;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectData.ProjectDraft;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.api.project.TradeProjectManagement;
import com.appnexus.supplychain.project.application.project.ProjectLifecycle.ApprovalStart;
import com.appnexus.supplychain.project.domain.project.ProjectDetailCategory;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 供应链业务项目写命令应用服务。
 *
 * <p>每次写入重新规划当前可信主体的操作权限与数据范围；父项目防环、草稿校验、金额计算及
 * 流程启动均在统一授权边界内完成。</p>
 */
public final class TradeProjectCommandService implements TradeProjectManagement {
    static final String OBJECT = "TradeProject";
    private static final String APPROVAL_REQUIRED = "PROJECT_APPROVAL_REQUIRED";
    private static final Set<String> BINDING_FAILURES = Set.of(
            "BUSINESS_OBJECT_FLOW_NOT_BOUND", "BUSINESS_OBJECT_FLOW_NOT_MATCHED",
            "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT", "BUSINESS_OBJECT_CONTRACT_CHANGED",
            "BUSINESS_OBJECT_TYPE_DISABLED", "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");

    private final AccessPlanning planning;
    private final ProjectDraftWriter writer;
    private final ProjectDraftPreparation preparation;
    private final ProjectLifecycle lifecycle;
    private final ProjectSubmissionValidator validator;
    private final ProjectBusinessClock clock;
    private final Supplier<BusinessObjectExecution> execution;

    /**
     * @param planning 统一权限规划
     * @param writer 草稿持久化与祖先链端口
     * @param preparation 草稿校验与服务端重算
     * @param lifecycle 生命周期与审批端口
     * @param validator 提交审批完整性校验
     * @param clock 租户业务时钟
     * @param execution 延迟解析的公共对象执行入口，避免与流程引擎形成装配环
     */
    public TradeProjectCommandService(AccessPlanning planning, ProjectDraftWriter writer,
                                      ProjectDraftPreparation preparation, ProjectLifecycle lifecycle,
                                      ProjectSubmissionValidator validator, ProjectBusinessClock clock,
                                      Supplier<BusinessObjectExecution> execution) {
        this.planning = planning;
        this.writer = writer;
        this.preparation = preparation;
        this.lifecycle = lifecycle;
        this.validator = validator;
        this.clock = clock;
        this.execution = execution;
    }

    /** {@inheritDoc} */
    @Override
    public UUID create(VerifiedTenantContext context, ProjectDraft draft) {
        AccessPlan plan = plan(context, CREATE_PERMISSION);
        return writer.create(plan, () -> preparation.prepare(context, draft, true));
    }

    /** {@inheritDoc} */
    @Override
    public void update(VerifiedTenantContext context, UUID id, long version, ProjectDraft draft) {
        requireId(id);
        requireVersion(version);
        AccessPlan plan = plan(context, UPDATE_PERMISSION);
        writer.update(plan, id, version, () -> preparation.prepare(context, draft, false));
    }

    /** {@inheritDoc} */
    @Override
    public void delete(VerifiedTenantContext context, UUID id, long version) {
        requireId(id);
        requireVersion(version);
        AccessPlan plan = plan(context, DELETE_PERMISSION);
        if (!plan.fields().isEmpty()) {
            throw new Rejection(403, "DATA_FIELD_WRITE_DENIED");
        }
        writer.delete(plan, id, version);
    }

    /** {@inheritDoc} */
    @Override
    public int copyPurLines(VerifiedTenantContext context, UUID id, long version,
                            String saleCategory, boolean replaceExisting) {
        requireId(id);
        requireVersion(version);
        if (saleCategory != null && !saleCategory.isBlank()) {
            try {
                ProjectDetailCategory cat = ProjectDetailCategory.valueOf(saleCategory.trim());
                if (!cat.isSale()) {
                    throw new ProjectRejection(400, "PROJECT_INVALID", "saleCategory", "目标类别须为 SALE110 或 SALE120");
                }
            } catch (IllegalArgumentException ex) {
                throw new ProjectRejection(400, "PROJECT_INVALID", "saleCategory", "目标类别须为 SALE110 或 SALE120");
            }
        }
        AccessPlan plan = plan(context, UPDATE_PERMISSION);
        return writer.copyPurLines(plan, id, version,
                saleCategory == null || saleCategory.isBlank() ? null : saleCategory.trim(), replaceExisting);
    }

    /** {@inheritDoc} */
    @Override
    public void submit(VerifiedTenantContext context, UUID id, long version, UUID requestId) {
        requireId(id);
        requireVersion(version);
        requireRequestId(requestId);
        AccessPlan plan = plan(context, SUBMIT_PERMISSION);
        lifecycle.submit(plan, id, version, TradeProject.Action.CREATE, requestId,
                submission -> validator.validate(submission, TradeProject.Action.CREATE),
                start(context, requestId));
    }

    /** {@inheritDoc} */
    @Override
    public UUID change(VerifiedTenantContext context, UUID id, long version) {
        requireId(id);
        requireVersion(version);
        return lifecycle.startChange(plan(context, CHANGE_PERMISSION), id, version);
    }

    /** {@inheritDoc} */
    @Override
    public void discardChange(VerifiedTenantContext context, UUID id, long version) {
        requireId(id);
        requireVersion(version);
        lifecycle.discardChange(plan(context, CHANGE_PERMISSION), id, version);
    }

    /** {@inheritDoc} */
    @Override
    public void submitChange(VerifiedTenantContext context, UUID id, long version, UUID requestId) {
        requireId(id);
        requireVersion(version);
        requireRequestId(requestId);
        AccessPlan plan = plan(context, CHANGE_PERMISSION);
        lifecycle.submit(plan, id, version, TradeProject.Action.CHANGE, requestId,
                submission -> validator.validate(submission, TradeProject.Action.CHANGE),
                start(context, requestId));
    }

    /** {@inheritDoc} */
    @Override
    public void terminate(VerifiedTenantContext context, UUID id, long version, LocalDate terminationDate,
                          String reason, UUID requestId) {
        requireId(id);
        requireVersion(version);
        requireRequestId(requestId);
        AccessPlan plan = plan(context, TERMINATE_PERMISSION);
        requireWritable(plan, "terminationDate", terminationDate);
        requireWritable(plan, "terminationReason", reason);
        if (terminationDate == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "terminationDate", "终止日期必填");
        }
        if (reason == null || reason.isBlank() || reason.codePointCount(0, reason.length()) > 500) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "terminationReason", "终止原因必填且不超过 500 字符");
        }
        lifecycle.terminate(plan, id, version, terminationDate, reason.trim(), requestId, clock,
                start(context, requestId));
    }

    /** {@inheritDoc} */
    @Override
    public void complete(VerifiedTenantContext context, UUID id, long version) {
        requireId(id);
        requireVersion(version);
        lifecycle.complete(plan(context, COMPLETE_PERMISSION), id, version);
    }

    /** {@inheritDoc} */
    @Override
    public void reopen(VerifiedTenantContext context, UUID id, long version) {
        requireId(id);
        requireVersion(version);
        lifecycle.reopen(plan(context, COMPLETE_PERMISSION), id, version, clock);
    }

    private ApprovalStart start(VerifiedTenantContext context, UUID requestId) {
        return (projectId, basisVersion, operationCode) -> {
            try {
                var result = execution.get().execute(
                        new Context(context.tenantId().toString(), context.accountId().toString(), requestId.toString()),
                        new BusinessObjectExecution.Request(OBJECT, projectId.toString(), operationCode,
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
            throw new ProjectRejection(403, "DATA_FIELD_WRITE_DENIED", field, "该字段受字段保护限制，不可提交");
        }
    }

    private static void requireId(UUID id) {
        if (id == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "id", "项目标识必填");
        }
    }

    private static void requireVersion(long version) {
        if (version < 0) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "version", "乐观锁版本不能为负数");
        }
    }

    private static void requireRequestId(UUID requestId) {
        if (requestId == null) {
            throw new ProjectRejection(400, "PROJECT_INVALID", "Idempotency-Key", "提交审批必须提供 UUID 幂等键");
        }
    }

    private AccessPlan plan(VerifiedTenantContext context, String permission) {
        if (context == null) {
            throw new Rejection(403, "PROJECT_ACCESS_DENIED");
        }
        return planning.plan(new Subject(context.accountId(), context.tenantId(), context.memberId(),
                context.personId(), context.organizationId()), permission, RESOURCE);
    }
}
