package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.ScopedWriteGate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 业务项目统一对象运行端口，仅服务公共审批桥接。
 *
 * <p>审批同意、驳回与撤回全部通过 {@link #completeApproval} 幂等回写；
 * 冻结记录中的 {@code state} 在待审态必须为字面量 {@code SUBMITTED}，{@code organizationId} 为业务部门。</p>
 */
public final class TradeProjectApprovalRuntime implements BusinessObjectRuntime {
    /** 审批冻结读取与终态回写共用的技术操作许可编码。 */
    public static final String APPROVAL_AUTHORITY = "system.supplychain.project.approval";
    private static final String OBJECT = "TradeProject";
    private static final Set<String> WORKFLOW_OPERATIONS = Set.of("submit", "submitChange", "terminate");
    private static final Set<String> RESULTS = Set.of("APPROVED", "REJECTED", "WITHDRAWN");

    private final ScopedWriteGate gate;
    private final ProjectApprovalStore store;
    private final ProjectBusinessClock clock;

    /**
     * @param gate 同事务系统操作许可门禁
     * @param store 审批记录读取与回写端口
     * @param clock 租户业务时钟
     */
    public TradeProjectApprovalRuntime(ScopedWriteGate gate, ProjectApprovalStore store, ProjectBusinessClock clock) {
        this.gate = gate;
        this.store = store;
        this.clock = clock;
    }

    /** {@inheritDoc} */
    @Override
    public Snapshot read(Context context, String objectType, String objectId, String operationCode,
                         long basisVersion, Set<String> fields) {
        if (!OBJECT.equals(objectType) || !WORKFLOW_OPERATIONS.contains(operationCode)) {
            throw denied();
        }
        ApprovalRecord record = approvalRecord(context, objectId, true);
        if (!context.actorId().equals(record.applicantId())) {
            throw denied();
        }
        if (basisVersion != record.version() || record.instanceId() != null || !"SUBMITTED".equals(record.state())) {
            throw new Rejection(409, "PROJECT_STATE_CONFLICT");
        }
        return new Snapshot(record.version(), record.organizationId(), record.values(), objectId);
    }

    /** 不提供可直接执行的通用命令入口。 */
    @Override
    public Result execute(Context context, String objectType, String objectId, String operationCode,
                          long basisVersion, Map<String, ?> values) {
        throw denied();
    }

    /** {@inheritDoc} */
    @Override
    public ApprovalRecord approvalRecord(Context context, String objectId, boolean lock) {
        uuid(objectId);
        gate.authorizeServiceRead(UUID.fromString(context.tenantId()), APPROVAL_AUTHORITY,
                List.of(objectId), () -> true);
        return store.approval(context.tenantId(), objectId, lock);
    }

    /** {@inheritDoc} */
    @Override
    public void completeApproval(Context context, String objectId, long basisVersion, String invocationId,
                                 String instanceId, String result) {
        if (!RESULTS.contains(result)) {
            throw denied();
        }
        uuid(objectId);
        gate.authorizeServiceRead(UUID.fromString(context.tenantId()), APPROVAL_AUTHORITY,
                List.of(objectId), () -> true);
        gate.authorizeServiceOperation(UUID.fromString(context.tenantId()), APPROVAL_AUTHORITY,
                List.of(objectId, context.actorId()), () -> true);
        store.complete(context.tenantId(), objectId, context.actorId(), basisVersion, invocationId,
                instanceId, result, clock);
    }

    private static void uuid(String value) {
        try {
            UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw denied();
        }
    }

    private static Rejection denied() {
        return new Rejection(403, "PROJECT_ACCESS_DENIED");
    }
}
