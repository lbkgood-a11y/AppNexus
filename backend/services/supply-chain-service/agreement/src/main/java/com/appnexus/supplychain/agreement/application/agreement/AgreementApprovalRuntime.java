package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.ScopedWriteGate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 协议的统一对象运行端口，只服务公共审批桥接。
 *
 * <p>终态只能由工作流可靠交付写入：没有可直接执行的业务命令，审批同意、驳回和撤回都经
 * {@link #completeApproval} 回写。冻结记录按可信租户和协议标识重读，版本、组织、申请人和实例
 * 由公共桥接逐项比对；同一轮次只应用一次，旧轮次的重放不会改动当前轮次或历史。</p>
 */
public final class AgreementApprovalRuntime implements BusinessObjectRuntime {
    /** 工作流内部冻结记录读取与终态回写共用的租户、协议键技术操作许可。 */
    public static final String APPROVAL_AUTHORITY = "system.supplychain.agreement.approval";
    private static final String OBJECT = "SupplyAgreement";
    private static final Set<String> WORKFLOW_OPERATIONS = Set.of("submit", "submitChange", "terminate");
    private static final Set<String> RESULTS = Set.of("APPROVED", "REJECTED", "WITHDRAWN");

    private final ScopedWriteGate gate;
    private final AgreementApprovalStore store;
    private final AgreementBusinessClock clock;

    /**
     * @param gate 事务内技术操作许可
     * @param store 审批记录读取与终态回写端口
     * @param clock 租户业务日期
     */
    public AgreementApprovalRuntime(ScopedWriteGate gate, AgreementApprovalStore store, AgreementBusinessClock clock) {
        this.gate = gate;
        this.store = store;
        this.clock = clock;
    }

    /**
     * 公共执行入口发起审批前的冻结读取。只接受本租户申请人刚冻结、尚未绑定实例的版本，
     * 并返回真实归属部门和记录标识，供统一授权复核行范围和字段保护。
     */
    @Override
    public Snapshot read(Context context, String objectType, String objectId, String operationCode,
                         long basisVersion, Set<String> fields) {
        if (!OBJECT.equals(objectType) || !WORKFLOW_OPERATIONS.contains(operationCode)) {
            throw denied();
        }
        var record = approvalRecord(context, objectId, true);
        if (!context.actorId().equals(record.applicantId())) {
            throw denied();
        }
        if (basisVersion != record.version() || record.instanceId() != null || !"SUBMITTED".equals(record.state())) {
            throw new Rejection(409, "AGREEMENT_STATE_CONFLICT");
        }
        return new Snapshot(record.version(), record.organizationId(), record.values(), objectId);
    }

    /** 没有可直接执行的协议命令；终态只由公共审批桥接交付。 */
    @Override
    public Result execute(Context context, String objectType, String objectId, String operationCode,
                          long basisVersion, Map<String, ?> values) {
        throw denied();
    }

    /** 公共审批桥接校验租户用户、任务资格和申请人后使用受控字段。 */
    @Override
    public ApprovalRecord approvalRecord(Context context, String objectId, boolean lock) {
        uuid(objectId);
        gate.authorizeServiceRead(UUID.fromString(context.tenantId()), APPROVAL_AUTHORITY,
                List.of(objectId), () -> true);
        return store.approval(context.tenantId(), objectId, lock);
    }

    /** 公共桥接已核验可信终态；存储层复核实例、申请人、版本和交付标识后原子签发。 */
    @Override
    public void completeApproval(Context context, String objectId, long basisVersion, String invocationId,
                                 String instanceId, String result) {
        if (!RESULTS.contains(result)) {
            throw denied();
        }
        // 回写要先在同一事务加锁重读冻结记录，读许可和写许可一并签发，回写不依赖调用方是否已读过。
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
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw denied();
        }
    }

    private static Rejection denied() {
        return new Rejection(403, "AGREEMENT_ACCESS_DENIED");
    }
}
