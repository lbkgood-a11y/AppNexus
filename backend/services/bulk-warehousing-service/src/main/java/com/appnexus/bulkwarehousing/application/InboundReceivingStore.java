package com.appnexus.bulkwarehousing.application;

import com.appnexus.bulkwarehousing.api.InboundReceiving.Notice;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.function.Supplier;

/** 入仓通知的持久化端口，主单和明细须在同一写事务内保存。 */
public interface InboundReceivingStore {
  /** @param work 同一数据源事务内执行的签发操作 @return 操作结果 */
  <T> T transaction(Supplier<T> work);

  /** 已锁原单的授权范围及版本。 */
  record Existing(String warehouseId,String ownerId,long version,String status,String approvalState,java.util.List<String> productIds,com.appnexus.bulkwarehousing.api.InboundReceiving.Driver driver) {}
  /** @param context 可信租户 @param id 通知 UUID @return 锁定原单，不存在时返回空 */
  Existing lock(VerifiedTenantContext context,String id);
  /** @param context 可信租户 @param notice 已验证的新主从内容 @param version 原单版本 */
  void update(VerifiedTenantContext context,Notice notice,long version);

  /** @param context 可信租户主体 @param notice 已验证通知 @param flowVersion 签发后采用的入仓执行版本 */
  void insertSubmitted(VerifiedTenantContext context,Notice notice,int flowVersion);

  /** 读取本轮冻结审批记录；终态交付前必须加行锁。 */
  com.appnexus.contracts.businessobject.BusinessObjectRuntime.ApprovalRecord approval(
      String tenant,String id,boolean lock);

  /** 绑定本次提交产生的工作流实例，要求原记录仍处于待审批状态。 */
  void bindApproval(String tenant,String id,String actor,String instance);

  /** 仅对匹配的审批轮次落地结果；通过时同一条语句签发。 */
  void finishApproval(String tenant,String id,String actor,long version,String invocation,String instance,String result);
}
