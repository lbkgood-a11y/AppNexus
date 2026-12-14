package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.AgreementDraft;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.util.Map;
import java.util.UUID;

/**
 * 协议草稿写入端口。新建与整体替换都必须在同一事务内完成锁定、范围核对、校验与写入，
 * 任一步失败不得留下部分内容。
 */
public interface AgreementDraftWriter {
    /**
     * 新建协议草稿及首个工作修订。
     *
     * @param plan 本次新建的权威许可计划
     * @param draft 客户端提交的草稿内容
     * @param prepare 在写入事务内执行的校验与金额计算，失败时整笔回滚
     * @return 新建协议标识
     */
    UUID create(AccessPlan plan, AgreementDraft draft, Preparation prepare);

    /**
     * 整体替换工作修订内容并推进协议版本。
     *
     * @param plan 本次保存的权威许可计划
     * @param id 协议标识
     * @param version 客户端读取的乐观锁版本
     * @param draft 客户端提交的草稿内容
     * @param prepare 在持锁后执行的校验与金额计算，失败时整笔回滚
     */
    void replace(AccessPlan plan, UUID id, long version, AgreementDraft draft, Preparation prepare);

    /**
     * 已锁定的草稿上下文。
     *
     * @param agreementNo 已有协议编号；新建时为空，由客户端草稿提供
     * @param type 已有协议类型；新建时为空，由客户端草稿提供
     * @param head 已锁定的协议头状态；新建时为尚未提交和生效的初始状态
     * @param revision 已锁定的工作修订原值；新建时为空，供受保护字段未提交时保留原值
     */
    record LockedDraft(String agreementNo, AgreementRevision.Type type, Agreement head,
                       Map<String, Object> revision) {}

    /** 草稿内容的校验与金额计算回调，在写事务内且持有协议锁时执行。 */
    @FunctionalInterface
    interface Preparation {
        /**
         * @param locked 已锁定的草稿上下文
         * @return 可直接持久化的修订内容
         */
        PreparedRevision prepare(LockedDraft locked);
    }
}
