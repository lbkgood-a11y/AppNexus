package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 协议生命周期写入端口。提交、变更、放弃变更和终止都在同一事务内完成锁定、范围核对、
 * 状态迁移、审批轮次登记、流程实例启动与绑定；任一步失败不得留下审批轮次、实例或半成品状态。
 */
public interface AgreementLifecycle {
    /**
     * 冻结工作修订并提交新建或变更审批。
     *
     * @param plan 本次操作的权威许可计划
     * @param id 协议标识
     * @param version 客户端读取的乐观锁版本
     * @param purpose 审批用途，只允许 CREATE 或 CHANGE
     * @param requestId 调用方提供的 UUID 幂等键
     * @param validation 持锁后执行的提交校验，失败时整笔回滚
     * @param start 启动流程实例并返回实例标识，失败时整笔回滚
     */
    void submit(AccessPlan plan, UUID id, long version, Agreement.Action purpose, UUID requestId,
                SubmissionValidation validation, ApprovalStart start);

    /**
     * 以当前生效修订为依据复制出变更草稿并切换工作修订指针。
     *
     * @param plan 本次操作的权威许可计划
     * @param id 协议标识
     * @param version 客户端读取的乐观锁版本
     * @return 新变更草稿的修订标识
     */
    UUID startChange(AccessPlan plan, UUID id, long version);

    /**
     * 放弃未在审批中的变更草稿；草稿保留为已放弃状态，生效修订不变。
     *
     * @param plan 本次操作的权威许可计划
     * @param id 协议标识
     * @param version 客户端读取的乐观锁版本
     */
    void discardChange(AccessPlan plan, UUID id, long version);

    /**
     * 提交终止审批；业务状态在终态交付前保持不变。
     *
     * @param plan 本次操作的权威许可计划
     * @param id 协议标识
     * @param version 客户端读取的乐观锁版本
     * @param terminationDate 申请终止业务日期
     * @param reason 终止原因
     * @param requestId 调用方提供的 UUID 幂等键
     * @param clock 业务日期端口，用于校验终止日期范围
     * @param start 启动流程实例并返回实例标识，失败时整笔回滚
     */
    void terminate(AccessPlan plan, UUID id, long version, LocalDate terminationDate, String reason,
                   UUID requestId, AgreementBusinessClock clock, ApprovalStart start);

    /**
     * 已锁定的工作修订及其从属内容，供提交校验在持锁状态下复核。
     *
     * @param head 已锁定并完成状态迁移的协议头
     * @param type 协议类型
     * @param revision 工作修订头字段
     * @param lines 工作修订明细，按稳定顺序排列
     * @param settlements 工作修订结算记录，按稳定顺序排列
     */
    record Submission(Agreement head, AgreementRevision.Type type, Map<String, Object> revision,
                      List<Map<String, Object>> lines, List<Map<String, Object>> settlements) {
    }

    /** 提交校验回调，在写事务内且持有协议锁时执行。 */
    @FunctionalInterface
    interface SubmissionValidation {
        /**
         * @param submission 已锁定的工作修订内容
         */
        void validate(Submission submission);
    }

    /** 流程实例启动回调，在同一事务内执行。 */
    @FunctionalInterface
    interface ApprovalStart {
        /**
         * @param operationCode 发起审批的对象操作编码
         * @param basisVersion 冻结后的协议版本，作为审批依据
         * @return 本轮流程实例标识
         */
        String start(String operationCode, long basisVersion);
    }
}
