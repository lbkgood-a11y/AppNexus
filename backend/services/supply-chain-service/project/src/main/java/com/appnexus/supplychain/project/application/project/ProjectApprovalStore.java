package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.businessobject.BusinessObjectRuntime.ApprovalRecord;

/** 项目审批冻结记录读取与终态回写输出端口。 */
public interface ProjectApprovalStore {
    /**
     * 读取本租户项目的当前审批冻结记录。
     *
     * @param tenantId 租户 UUID 字符串
     * @param projectId 项目 UUID 字符串
     * @param lock 是否加行锁
     * @return 供公共审批桥接使用的记录快照
     */
    ApprovalRecord approval(String tenantId, String projectId, boolean lock);

    /**
     * 原子回写工作流终态。
     *
     * @param tenantId 租户 UUID 字符串
     * @param projectId 项目 UUID 字符串
     * @param actorId 发起本轮审批的申请人 UUID 字符串
     * @param basisVersion 冻结依据版本
     * @param deliveryId 终态交付幂等键
     * @param instanceId 工作流实例标识
     * @param result 终态结果 APPROVED/REJECTED/WITHDRAWN
     * @param clock 租户业务时钟
     */
    void complete(String tenantId, String projectId, String actorId, long basisVersion,
                  String deliveryId, String instanceId, String result, ProjectBusinessClock clock);
}
