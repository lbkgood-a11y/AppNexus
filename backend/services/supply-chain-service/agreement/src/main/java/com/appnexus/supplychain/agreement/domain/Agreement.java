package com.appnexus.supplychain.agreement.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * 协议头的生命周期状态。每次合法转换返回新状态，调用方须在同一事务内锁定协议、
 * 核对请求版本，并持久化头、受影响修订及审批轮次。
 *
 * @param status 业务状态，与审批状态独立
 * @param pendingAction 当前未完成事项
 * @param approvalState 当前轮次审批状态，尚无审批时为空
 * @param approvalRound 已发起轮次，从零开始
 * @param revisionNo 当前生效版本号，从未生效时为零
 * @param currentRevisionId 当前生效修订标识，首次生效前为空
 * @param workingRevisionId 草稿或审批中修订标识，无工作修订时为空
 * @param terminationDate 申请或已批准的终止业务日期
 * @param terminationReason 终止原因，申请驳回或撤回后清空
 * @param version 协议乐观锁版本，每次成功写入推进一次
 */
public record Agreement(Status status, Action pendingAction, ApprovalState approvalState,
                        int approvalRound, int revisionNo, UUID currentRevisionId, UUID workingRevisionId,
                        LocalDate terminationDate, String terminationReason, long version) {
    /** 对外协议业务状态。 */
    public enum Status { DRAFT, EFFECTIVE, EXPIRED, TERMINATED }

    /** 待处理的协议事项，与审批流程用途一一对应。 */
    public enum Action { NONE, CREATE, CHANGE, TERMINATION }

    /** 当前审批轮次状态，与公共审批桥接使用相同值。 */
    public enum ApprovalState { SUBMITTED, APPROVED, REJECTED, WITHDRAWN }

    /** 便于应用层映射设计约定的业务错误码。 */
    public static final class Conflict extends IllegalStateException {
        private final String code;

        private Conflict(String code, String message) {
            super(message);
            this.code = code;
        }

        /** @return 对应协议接口的稳定业务错误码 */
        public String code() {
            return code;
        }
    }

    /**
     * 初始化首份协议草稿。
     *
     * @param revisionId 服务端生成的初始修订标识
     * @return 未提交和未生效的协议状态
     */
    public static Agreement draft(UUID revisionId) {
        return new Agreement(Status.DRAFT, Action.NONE, null, 0, 0, null,
                Objects.requireNonNull(revisionId), null, null, 0);
    }

    /**
     * 核对用户编辑依据。
     *
     * @param expectedVersion 用户读取的头版本号
     * @throws Conflict 版本过期
     */
    public void requireVersion(long expectedVersion) {
        if (version != expectedVersion) {
            throw new Conflict("AGREEMENT_VERSION_CONFLICT", "协议已被修改，请重新读取");
        }
    }

    /**
     * 保存唯一工作修订后推进协议版本。
     *
     * @param expectedVersion 用户读取的头版本号
     * @return 同一工作修订上的新协议状态
     * @throws Conflict 版本过期、无工作修订或审批锁定内容
     */
    public Agreement save(long expectedVersion) {
        requireVersion(expectedVersion);
        require(workingRevisionId != null && !submitted(), "当前没有可编辑的协议修订");
        return next(status, pendingAction, approvalState, approvalRound, revisionNo, currentRevisionId,
                workingRevisionId, terminationDate, terminationReason);
    }

    /**
     * 校验草稿可以物理删除，持久化端负责按外键顺序清理从属记录。
     *
     * @param expectedVersion 用户读取的头版本号
     * @throws Conflict 版本过期、已有生效修订或处于审批中
     */
    public void requireDeletable(long expectedVersion) {
        requireVersion(expectedVersion);
        require(status == Status.DRAFT && currentRevisionId == null && !submitted(), "仅未生效且未在审批中的草稿可删除");
    }

    /**
     * 以当前生效修订为依据启动变更或续期，调用方同步复制原版从属内容。
     *
     * @param expectedVersion 用户读取的头版本号
     * @param newRevisionId 服务端生成的新工作修订标识
     * @return 同时保留生效指针和工作指针的协议状态
     * @throws Conflict 协议已终止、从未生效、已有待处理事项或版本过期
     */
    public Agreement startChange(long expectedVersion, UUID newRevisionId) {
        requireVersion(expectedVersion);
        if (status == Status.TERMINATED) {
            throw new Conflict("AGREEMENT_RENEWAL_NOT_ALLOWED", "已终止的协议不可变更或续期");
        }
        require(status == Status.EFFECTIVE || status == Status.EXPIRED, "协议尚未生效");
        requireIdle();
        if (Objects.requireNonNull(newRevisionId).equals(currentRevisionId)) {
            throw new IllegalArgumentException("工作修订须使用新的标识");
        }
        return next(status, Action.CHANGE, null, approvalRound, revisionNo, currentRevisionId,
                newRevisionId, null, null);
    }

    /**
     * 放弃变更，调用方将旧工作修订记为 DISCARDED 并保留历史。
     *
     * @param expectedVersion 用户读取的头版本号
     * @return 清除工作修订指针的协议状态
     * @throws Conflict 无可放弃的变更、审批中或版本过期
     */
    public Agreement discardChange(long expectedVersion) {
        requireVersion(expectedVersion);
        require(pendingAction == Action.CHANGE && !submitted(), "当前变更不可放弃");
        return next(status, Action.NONE, approvalState, approvalRound, revisionNo, currentRevisionId,
                null, null, null);
    }

    /**
     * 冻结已通过提交校验的工作修订，申请实例绑定须与该状态同事务完成。
     *
     * @param expectedVersion 用户读取的头版本号
     * @param action 新建或变更审批用途
     * @return 新审批轮次的协议状态
     * @throws Conflict 当前事项与审批用途不匹配、已提交或版本过期
     */
    public Agreement submit(long expectedVersion, Action action) {
        requireVersion(expectedVersion);
        boolean eligible = switch (action) {
            case CREATE -> status == Status.DRAFT && pendingAction == Action.NONE;
            case CHANGE -> pendingAction == Action.CHANGE;
            default -> false;
        };
        require(eligible && workingRevisionId != null && !submitted(), "当前协议不可提交该用途的审批");
        return next(status, action, ApprovalState.SUBMITTED, Math.incrementExact(approvalRound),
                revisionNo, currentRevisionId, workingRevisionId, null, null);
    }

    /**
     * 发起终止审批，业务状态保留至审批终态。
     *
     * @param expectedVersion 用户读取的头版本号
     * @param requestedDate 申请终止业务日期，范围为当日至当前生效修订失效日，含两端
     * @param reason 必填终止原因，最多 500 字符
     * @param today 租户时区的业务当日
     * @param expiryDate 当前生效修订的失效日
     * @return 新终止审批轮次的协议状态
     * @throws Conflict 协议未生效、存在待处理事项或版本过期
     * @throws IllegalArgumentException 终止日期或原因无效
     */
    public Agreement terminate(long expectedVersion, LocalDate requestedDate, String reason,
                               LocalDate today, LocalDate expiryDate) {
        requireVersion(expectedVersion);
        require(status == Status.EFFECTIVE, "仅已生效协议可申请终止");
        requireIdle();
        if (requestedDate == null || requestedDate.isBefore(today) || requestedDate.isAfter(expiryDate)) {
            throw new IllegalArgumentException("终止日期须在业务当日与协议失效日之间");
        }
        if (reason == null || reason.isBlank() || reason.codePointCount(0, reason.length()) > 500) {
            throw new IllegalArgumentException("终止原因必填且不得超过 500 字符");
        }
        return next(status, Action.TERMINATION, ApprovalState.SUBMITTED, Math.incrementExact(approvalRound),
                revisionNo, currentRevisionId, null, requestedDate, reason);
    }

    /**
     * 计算审批终态后的头状态。调用方须先在同一事务验证实例、申请人和交付标识，
     * 成功变更时先封存旧修订，再生效新修订以满足当前修订唯一约束。
     *
     * @param basisVersion 审批冻结的头版本
     * @param result APPROVED、REJECTED 或 WITHDRAWN
     * @param today 租户时区的业务当日，变更通过时使用
     * @param revisionExpiry 工作修订失效日，变更通过时必填
     * @return 审批终态后的协议状态
     * @throws Conflict 审批依据已过期或不在审批中
     * @throws IllegalArgumentException 结果不是终态
     */
    public Agreement completeApproval(long basisVersion, ApprovalState result,
                                      LocalDate today, LocalDate revisionExpiry) {
        requireVersion(basisVersion);
        require(submitted() && pendingAction != Action.NONE, "协议没有进行中的审批");
        if (result == null || result == ApprovalState.SUBMITTED) {
            throw new IllegalArgumentException("审批结果须为终态");
        }
        if (result != ApprovalState.APPROVED) {
            Action remaining = pendingAction == Action.CHANGE ? Action.CHANGE : Action.NONE;
            return next(status, remaining, result, approvalRound, revisionNo, currentRevisionId,
                    workingRevisionId, null, null);
        }
        if (pendingAction == Action.TERMINATION) {
            return next(Status.TERMINATED, Action.NONE, result, approvalRound, revisionNo, currentRevisionId,
                    null, terminationDate, terminationReason);
        }
        Status updatedStatus = pendingAction == Action.CHANGE && revisionExpiry.isBefore(today)
                ? Status.EXPIRED : Status.EFFECTIVE;
        return next(updatedStatus, Action.NONE, result, approvalRound, Math.incrementExact(revisionNo),
                workingRevisionId, null, null, null);
    }

    /**
     * 到期处理保留未提交的变更草稿，跳过审批中的依据版本。
     *
     * @param today 租户时区的业务当日
     * @param expiryDate 当前生效修订的失效日，含当日
     * @return 到期时返回推进版本后的状态，否则返回当前对象
     */
    public Agreement expire(LocalDate today, LocalDate expiryDate) {
        if (status != Status.EFFECTIVE || submitted() || !today.isAfter(expiryDate)) {
            return this;
        }
        return next(Status.EXPIRED, pendingAction, approvalState, approvalRound, revisionNo, currentRevisionId,
                workingRevisionId, terminationDate, terminationReason);
    }

    /**
     * 判断当前版本在请求业务日是否可引用，调用方另行执行操作授权和客商、明细范围。
     *
     * @param businessDate 下游单据业务日期
     * @param effectiveDate 当前版生效日期，含当日
     * @param expiryDate 当前版失效日期，含当日
     * @return 业务状态和日期均允许引用时为 true
     */
    public boolean effectiveOn(LocalDate businessDate, LocalDate effectiveDate, LocalDate expiryDate) {
        boolean eligible = status == Status.EFFECTIVE
                || (status == Status.TERMINATED && businessDate.isBefore(terminationDate));
        return eligible && !businessDate.isBefore(effectiveDate) && !businessDate.isAfter(expiryDate);
    }

    private boolean submitted() {
        return approvalState == ApprovalState.SUBMITTED;
    }

    private void requireIdle() {
        if (pendingAction != Action.NONE || submitted()) {
            throw new Conflict("AGREEMENT_CHANGE_IN_PROGRESS", "存在进行中的协议事项");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new Conflict("AGREEMENT_STATE_CONFLICT", message);
        }
    }

    private Agreement next(Status nextStatus, Action action, ApprovalState approval, int round, int revision,
                           UUID current, UUID working, LocalDate endDate, String reason) {
        return new Agreement(nextStatus, action, approval, round, revision, current, working,
                endDate, reason, Math.incrementExact(version));
    }
}
