package com.appnexus.supplychain.agreement.api.agreement;

/**
 * 协议自动到期扫描公开用例。
 *
 * <p>仅由进程内固定定时调度触发，按各租户配置的业务时区计算业务当日：
 * 当前状态为 {@code EFFECTIVE}、无审批中事项（{@code approval_state <> 'SUBMITTED'}）且当前生效修订的
 * {@code expiry_date < 业务当日} 的协议转为 {@code EXPIRED}，保留尚未提交的变更草稿与审计历史。</p>
 */
public interface ExpireAgreementsUseCase {
    /** 登记在 {@code SupplyAgreement} 唯一声明中的固定计划操作标识。 */
    String OPERATION = "SupplyAgreement.expire";
    /** 平台调度统一准入与数据库范围门禁共用的系统权限键。 */
    String AUTHORITY = "system.supplychain.agreement.expire";

    /**
     * 按租户分批扫描并流转已过失效日的生效协议。
     *
     * @return 本轮实际转为 {@code EXPIRED} 的协议总条数
     */
    int expireDueAgreements();
}
