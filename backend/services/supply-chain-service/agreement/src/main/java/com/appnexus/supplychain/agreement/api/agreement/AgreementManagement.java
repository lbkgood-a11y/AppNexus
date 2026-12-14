package com.appnexus.supplychain.agreement.api.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.AgreementDraft;
import java.time.LocalDate;
import java.util.UUID;

/** 协议管理写入口，承接草稿的新建、保存、删除以及提交审批、变更与终止。 */
public interface AgreementManagement {
    String DELETE_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":delete";
    String CREATE_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":create";
    String UPDATE_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":update";
    /** 提交新建审批的操作权限。 */
    String SUBMIT_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":submit";
    /** 发起变更、放弃变更与提交变更审批共用的操作权限。 */
    String CHANGE_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":change";
    /** 提交终止审批的操作权限。 */
    String TERMINATE_PERMISSION = ReadAgreementsUseCase.RESOURCE + ":terminate";

    /**
     * 原子删除从未生效且未在审批中的草稿及其从属内容。
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本，从零开始
     */
    void delete(VerifiedTenantContext context, UUID id, long version);

    /**
     * 新建协议草稿，同时写入首个工作修订及其明细、结算与条款。
     *
     * @param context 安全边界验证的租户成员
     * @param draft 协议草稿内容；金额由服务端计算
     * @return 新建协议标识
     */
    UUID create(VerifiedTenantContext context, AgreementDraft draft);

    /**
     * 整体替换工作修订的内容并推进协议版本。协议号与协议类型不可修改。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本，从零开始
     * @param draft 协议草稿内容；金额由服务端计算
     */
    void update(VerifiedTenantContext context, UUID id, long version, AgreementDraft draft);

    /**
     * 提交新建审批。冻结工作修订、登记审批轮次、启动流程实例并绑定，全部在同一事务内完成；
     * 无有效流程绑定或提交校验不通过时整笔回滚，不留下审批轮次或实例。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本，从零开始
     * @param requestId 调用方提供的 UUID 幂等键，同一次用户命令重试时保持不变
     */
    void submit(VerifiedTenantContext context, UUID id, long version, UUID requestId);

    /**
     * 以当前生效修订为依据发起变更或续期，复制头、明细、结算与条款为新的变更草稿。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本
     * @return 新变更草稿的修订标识
     */
    UUID change(VerifiedTenantContext context, UUID id, long version);

    /**
     * 放弃未在审批中的变更草稿；草稿保留为已放弃状态，当前生效修订不受影响。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本
     */
    void discardChange(VerifiedTenantContext context, UUID id, long version);

    /**
     * 提交变更审批。变更原因随草稿保存，提交时必须已填写。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本
     * @param requestId 调用方提供的 UUID 幂等键，同一次用户命令重试时保持不变
     */
    void submitChange(VerifiedTenantContext context, UUID id, long version, UUID requestId);

    /**
     * 提交终止审批。终止日期须在租户业务当日与当前生效修订失效日之间，含两端。
     *
     * @param context 安全边界验证的租户成员
     * @param id 协议 UUID
     * @param version 详情读取的最新乐观锁版本
     * @param terminationDate 申请终止业务日期
     * @param reason 终止原因，必填，最多 500 字符
     * @param requestId 调用方提供的 UUID 幂等键，同一次用户命令重试时保持不变
     */
    void terminate(VerifiedTenantContext context, UUID id, long version, LocalDate terminationDate,
                   String reason, UUID requestId);
}
