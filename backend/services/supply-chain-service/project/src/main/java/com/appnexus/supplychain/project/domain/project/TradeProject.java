package com.appnexus.supplychain.project.domain.project;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * 业务项目聚合头及其正交状态机（对齐 Q5/Q12）。
 *
 * <p>主状态 {@link Status} 与待办审批用途 {@link Action}、本轮审批状态 {@link ApprovalState} 相互正交：
 * 草稿删除仅限从未生效且不在审批中的 {@link Status#DRAFT}；完结/重开仅作用于生效态与完结态；
 * 终止必须走工作流审批且终态不可逆（无取消作废）；变更草稿独立存在于 {@code workingRevisionId}，
 * 审批通过前不影响当前生效修订。</p>
 */
public record TradeProject(
        UUID id,
        Status status,
        Action pendingAction,
        ApprovalState approvalState,
        int approvalRound,
        UUID currentRevisionId,
        UUID workingRevisionId,
        int revisionNo,
        LocalDate terminationDate,
        String terminationReason,
        long version) {

    /** 项目主生命周期状态。 */
    public enum Status {
        /** 从未生效的草稿。 */
        DRAFT,
        /** 已生效，可供下游合同引用（在有效期内）。 */
        EFFECTIVE,
        /** 已人工完结，允许重开为生效态。 */
        COMPLETED,
        /** 已超过失效日期自动过期。 */
        EXPIRED,
        /** 已通过终止审批终结，不可逆。 */
        TERMINATED
    }

    /** 当前待处理审批用途。 */
    public enum Action {
        /** 无待办审批。 */
        NONE,
        /** 新建审批或变更前草稿。 */
        CREATE,
        /** 变更审批或变更草稿。 */
        CHANGE,
        /** 终止审批。 */
        TERMINATION
    }

    /** 审批轮次状态。 */
    public enum ApprovalState {
        /** 审批流程进行中。 */
        SUBMITTED,
        /** 已同意。 */
        APPROVED,
        /** 已驳回。 */
        REJECTED,
        /** 已撤回。 */
        WITHDRAWN
    }

    /** 携带稳定错误码的领域状态冲突异常。 */
    public static final class Conflict extends RuntimeException {
        private final String code;

        /** @param code 稳定业务错误码 */
        public Conflict(String code) {
            super(code);
            this.code = code;
        }

        /** @return 稳定业务错误码 */
        public String code() {
            return code;
        }
    }

    /**
     * 创建一个从未生效的项目草稿头。
     *
     * @param id 项目 UUID
     * @param revisionId 首个工作修订 UUID
     * @return 初始草稿状态
     */
    public static TradeProject draft(UUID id, UUID revisionId) {
        return new TradeProject(id, Status.DRAFT, Action.CREATE, null, 0, null, revisionId, 0, null, null, 0L);
    }

    /** @return 当前是否处于审批中（锁定写操作与生命周期推进） */
    public boolean isInApproval() {
        return approvalState == ApprovalState.SUBMITTED;
    }

    /**
     * 校验是否允许修改草稿或复制明细。
     *
     * @param expectedVersion 调用方持有的乐观锁版本
     * @return 本身
     */
    public TradeProject assertEditable(long expectedVersion) {
        requireVersion(expectedVersion);
        if (isInApproval() || workingRevisionId == null
                || (status != Status.DRAFT && status != Status.EFFECTIVE && status != Status.EXPIRED)) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        return this;
    }

    /**
     * 校验是否允许物理删除草稿（仅从未生效且非审批中的草稿）。
     *
     * @param expectedVersion 乐观锁版本
     */
    public void assertDeletable(long expectedVersion) {
        requireVersion(expectedVersion);
        if (status != Status.DRAFT || currentRevisionId != null || revisionNo > 0 || isInApproval()) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
    }

    /**
     * 提交新建或变更审批，冻结工作修订并推进轮次与版本。
     *
     * @param expectedVersion 乐观锁版本
     * @param purpose CREATE 或 CHANGE
     * @return 提交后的项目头
     */
    public TradeProject submit(long expectedVersion, Action purpose) {
        requireVersion(expectedVersion);
        if (isInApproval() || workingRevisionId == null) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        if (purpose == Action.CREATE && status != Status.DRAFT) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        if (purpose == Action.CHANGE && (currentRevisionId == null || pendingAction != Action.CHANGE)) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        if (purpose != Action.CREATE && purpose != Action.CHANGE) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        return new TradeProject(id, status, purpose, ApprovalState.SUBMITTED, approvalRound + 1,
                currentRevisionId, workingRevisionId, revisionNo, terminationDate, terminationReason, version + 1);
    }

    /**
     * 基于当前生效修订发起变更草稿（允许生效态或已过期态续期变更）。
     *
     * @param expectedVersion 乐观锁版本
     * @param newWorkingRevisionId 新变更草稿修订 UUID
     * @return 变更后的项目头
     */
    public TradeProject startChange(long expectedVersion, UUID newWorkingRevisionId) {
        requireVersion(expectedVersion);
        if (isInApproval() || (status != Status.EFFECTIVE && status != Status.EXPIRED) || currentRevisionId == null) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        if (workingRevisionId != null) {
            throw new Conflict("PROJECT_CHANGE_IN_PROGRESS");
        }
        return new TradeProject(id, status, Action.CHANGE, null, approvalRound,
                currentRevisionId, Objects.requireNonNull(newWorkingRevisionId), revisionNo,
                terminationDate, terminationReason, version + 1);
    }

    /**
     * 放弃未在审批中的变更草稿，保留当前生效修订不受影响。
     *
     * @param expectedVersion 乐观锁版本
     * @return 放弃变更后的项目头
     */
    public TradeProject discardChange(long expectedVersion) {
        requireVersion(expectedVersion);
        if (isInApproval() || pendingAction != Action.CHANGE || workingRevisionId == null || currentRevisionId == null) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        return new TradeProject(id, status, Action.NONE, null, approvalRound,
                currentRevisionId, null, revisionNo, terminationDate, terminationReason, version + 1);
    }

    /**
     * 发起终止审批。终止日期必须落入租户业务当日与生效失效日之间（含两端）。
     *
     * @param expectedVersion 乐观锁版本
     * @param date 申请终止日期
     * @param reason 终止原因，必填，最多 500 字符
     * @param today 租户业务当日
     * @param expiryDate 当前生效修订失效日，可空
     * @return 发起终止后的项目头
     */
    public TradeProject terminate(long expectedVersion, LocalDate date, String reason,
                                  LocalDate today, LocalDate expiryDate) {
        requireVersion(expectedVersion);
        if (isInApproval() || (status != Status.EFFECTIVE && status != Status.COMPLETED)
                || currentRevisionId == null || workingRevisionId != null) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        if (date == null) {
            throw new IllegalArgumentException("终止日期必填");
        }
        if (today != null && date.isBefore(today)) {
            throw new IllegalArgumentException("终止日期不能早于业务当日");
        }
        if (expiryDate != null && date.isAfter(expiryDate)) {
            throw new IllegalArgumentException("终止日期不能晚于当前生效失效日期");
        }
        String cleanReason = reason == null ? "" : reason.trim();
        if (cleanReason.isEmpty() || cleanReason.length() > 500) {
            throw new IllegalArgumentException("终止原因必填且不超过 500 字符");
        }
        return new TradeProject(id, status, Action.TERMINATION, ApprovalState.SUBMITTED, approvalRound + 1,
                currentRevisionId, null, revisionNo, date, cleanReason, version + 1);
    }

    /**
     * 完结已生效项目。
     *
     * @param expectedVersion 乐观锁版本
     * @return 完结后的项目头
     */
    public TradeProject complete(long expectedVersion) {
        requireVersion(expectedVersion);
        if (isInApproval() || status != Status.EFFECTIVE || workingRevisionId != null) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        return new TradeProject(id, Status.COMPLETED, Action.NONE, approvalState, approvalRound,
                currentRevisionId, null, revisionNo, terminationDate, terminationReason, version + 1);
    }

    /**
     * 重开已完结项目。若当前业务日已过生效修订失效日，则直接恢复为过期态。
     *
     * @param expectedVersion 乐观锁版本
     * @param today 租户业务当日
     * @param expiryDate 当前生效修订失效日，可空
     * @return 重开后的项目头
     */
    public TradeProject reopen(long expectedVersion, LocalDate today, LocalDate expiryDate) {
        requireVersion(expectedVersion);
        if (isInApproval() || status != Status.COMPLETED) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        Status next = (expiryDate != null && today != null && expiryDate.isBefore(today))
                ? Status.EXPIRED : Status.EFFECTIVE;
        return new TradeProject(id, next, Action.NONE, approvalState, approvalRound,
                currentRevisionId, null, revisionNo, terminationDate, terminationReason, version + 1);
    }

    /**
     * 回写工作流终态（APPROVED / REJECTED / WITHDRAWN）。
     *
     * @param expectedVersion 发起审批时的依据版本
     * @param outcome 工作流终态
     * @param today 租户业务当日
     * @param workingExpiryDate 本次提交修订（新建/变更）或当前生效修订（终止）的失效日
     * @return 回写后的项目头
     */
    public TradeProject completeApproval(long expectedVersion, ApprovalState outcome,
                                         LocalDate today, LocalDate workingExpiryDate) {
        requireVersion(expectedVersion);
        if (!isInApproval() || outcome == ApprovalState.SUBMITTED) {
            throw new Conflict("PROJECT_STATE_CONFLICT");
        }
        boolean approved = outcome == ApprovalState.APPROVED;
        return switch (pendingAction) {
            case CREATE -> {
                if (approved) {
                    Status nextStatus = (workingExpiryDate != null && today != null && workingExpiryDate.isBefore(today))
                            ? Status.EXPIRED : Status.EFFECTIVE;
                    yield new TradeProject(id, nextStatus, Action.NONE, outcome, approvalRound,
                            workingRevisionId, null, revisionNo + 1, null, null, version + 1);
                }
                yield new TradeProject(id, Status.DRAFT, Action.CREATE, outcome, approvalRound,
                        null, workingRevisionId, revisionNo, null, null, version + 1);
            }
            case CHANGE -> {
                if (approved) {
                    Status nextStatus = (workingExpiryDate != null && today != null && workingExpiryDate.isBefore(today))
                            ? Status.EXPIRED : Status.EFFECTIVE;
                    yield new TradeProject(id, nextStatus, Action.NONE, outcome, approvalRound,
                            workingRevisionId, null, revisionNo + 1, null, null, version + 1);
                }
                yield new TradeProject(id, status, Action.CHANGE, outcome, approvalRound,
                        currentRevisionId, workingRevisionId, revisionNo, terminationDate, terminationReason, version + 1);
            }
            case TERMINATION -> {
                if (approved) {
                    yield new TradeProject(id, Status.TERMINATED, Action.NONE, outcome, approvalRound,
                            currentRevisionId, null, revisionNo, terminationDate, terminationReason, version + 1);
                }
                yield new TradeProject(id, status, Action.NONE, outcome, approvalRound,
                        currentRevisionId, null, revisionNo, null, null, version + 1);
            }
            case NONE -> throw new Conflict("PROJECT_STATE_CONFLICT");
        };
    }

    /**
     * 到期扫描状态推进。仅作用于已生效、不在审批中且失效日早于业务当日的项目；
     * 若项目存在未提交的变更草稿，予以保留。
     *
     * @param today 租户业务当日
     * @param expiryDate 当前生效修订失效日
     * @return 满足过期条件时返回版本递增后的 EXPIRED 头，否则返回自身
     */
    public TradeProject expire(LocalDate today, LocalDate expiryDate) {
        if (status != Status.EFFECTIVE || isInApproval() || expiryDate == null || today == null
                || !expiryDate.isBefore(today)) {
            return this;
        }
        return new TradeProject(id, Status.EXPIRED, pendingAction, approvalState, approvalRound,
                currentRevisionId, workingRevisionId, revisionNo, terminationDate, terminationReason, version + 1);
    }

    private void requireVersion(long expectedVersion) {
        if (expectedVersion != version) {
            throw new Conflict("PROJECT_VERSION_CONFLICT");
        }
    }
}
