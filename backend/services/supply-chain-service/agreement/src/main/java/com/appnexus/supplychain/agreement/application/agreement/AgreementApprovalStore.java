package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime.ApprovalRecord;

/**
 * 协议审批记录端口，仅供公共审批桥接在事务内调用。读取和终态回写都按可信租户和协议标识定位，
 * 不接受客户端提供的业务事实；返回值不作为浏览器响应。
 */
public interface AgreementApprovalStore {
    /**
     * 读取当前审批轮次的冻结记录。
     *
     * @param tenant 可信租户 UUID 文本
     * @param id 协议 UUID 文本
     * @param lock 是否加行锁；终态写入必须为 true
     * @return 真实业务关联及非敏感契约字段
     */
    ApprovalRecord approval(String tenant, String id, boolean lock);

    /**
     * 保存已通过公共桥接验证的终态及交付回执，必须加入调用者事务。
     * 同一轮次只应用一次；影响行数不等于一即拒绝，不改动当前轮次和历史。
     *
     * @param tenant 可信租户 UUID 文本
     * @param id 协议 UUID 文本
     * @param actor 交付身份，即本轮发起账号
     * @param basisVersion 审批冻结的协议版本
     * @param deliveryId 工作流稳定交付标识
     * @param instanceId 与记录一致的本轮流程实例
     * @param result 终态，APPROVED、REJECTED 或 WITHDRAWN
     * @param clock 业务日期端口，变更通过时按新失效日重算业务状态
     */
    void complete(String tenant, String id, String actor, long basisVersion, String deliveryId,
                  String instanceId, String result, AgreementBusinessClock clock);
}
