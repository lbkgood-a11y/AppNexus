package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 项目生命周期写入端口：提交审批、发起/放弃变更、终止、完结与重开。 */
public interface ProjectLifecycle {
    /** 启动工作流实例回调。 */
    @FunctionalInterface
    interface ApprovalStart {
        /**
         * @param projectId 项目 UUID
         * @param basisVersion 冻结后提交给流程的版本
         * @param operationCode 操作编码（submit/submitChange/terminate）
         * @return 新创建的工作流实例标识
         */
        String start(UUID projectId, long basisVersion, String operationCode);
    }

    /** 提交前修订内容校验回调。 */
    @FunctionalInterface
    interface SubmissionValidation {
        /** @param submission 锁定的项目头、修订头与双侧明细 */
        void validate(Submission submission);
    }

    /** 提交审批锁定的快照。 */
    record Submission(TradeProject project, Map<String, Object> revision,
                      List<Map<String, Object>> purLines, List<Map<String, Object>> saleLines) {
    }

    /** 提交新建或变更审批，冻结工作修订、写入轮次、启动并绑定工作流实例（同一事务）。 */
    void submit(AccessPlan plan, UUID id, long version, TradeProject.Action purpose, UUID requestId,
                SubmissionValidation validation, ApprovalStart start);

    /** 基于生效修订创建变更草稿修订。 */
    UUID startChange(AccessPlan plan, UUID id, long version);

    /** 放弃未在审批中的变更草稿。 */
    void discardChange(AccessPlan plan, UUID id, long version);

    /** 提交终止审批。 */
    void terminate(AccessPlan plan, UUID id, long version, LocalDate terminationDate, String reason,
                   UUID requestId, ProjectBusinessClock clock, ApprovalStart start);

    /** 完结已生效项目。 */
    void complete(AccessPlan plan, UUID id, long version);

    /** 重开已完结项目。 */
    void reopen(AccessPlan plan, UUID id, long version, ProjectBusinessClock clock);
}
