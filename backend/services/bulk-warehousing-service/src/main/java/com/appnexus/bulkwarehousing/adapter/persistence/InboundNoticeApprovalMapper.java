package com.appnexus.bulkwarehousing.adapter.persistence;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 通知审批固定语句。内部回执依赖租户及单据级许可，可在无 HTTP 会话的交付事务中执行。 */
@Mapper
@PlatformScoped(tables={"bw_inbound_notice"})
public interface InboundNoticeApprovalMapper {
  /** 查询唯一冻结版本，避免读取司机或明细原文；交付时以行锁串行化回执。 */
  @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inbound.approval",serviceKeys={"id"},serviceRead=true)
  @Select("""
      <script>
      SELECT version,notice_no AS noticeNo,BIN_TO_UUID(created_by) AS applicant,
             approval_state AS state,approval_instance_id AS instance,approval_delivery_id AS delivery
      FROM bw_inbound_notice
      WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND approval_state IS NOT NULL
      <if test="lock">FOR UPDATE</if>
      </script>
      """)
  Map<String,Object> approval(@Param("tenant") String tenant,@Param("id") String id,@Param("lock") boolean lock);

  /** 与新建通知及启动流程同事务绑定一次，避免交付落到其他实例。 */
  @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inbound.approval",serviceKeys={"id","actor"})
  @Update("""
      UPDATE bw_inbound_notice SET approval_instance_id=#{instance}
      WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND created_by=UUID_TO_BIN(#{actor})
        AND approval_state='SUBMITTED' AND approval_instance_id IS NULL AND status='DRAFT'
      """)
  int bind(@Param("tenant") String tenant,@Param("id") String id,@Param("actor") String actor,
      @Param("instance") String instance);

  /** 可信批准一次性签发；拒绝结束通知，重复回执由公共桥接校验后不再更新。 */
  @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inbound.approval",serviceKeys={"id","actor"})
  @Update("""
      UPDATE bw_inbound_notice
      SET status=CASE WHEN #{result}='APPROVED' THEN 'ISSUED' ELSE 'CANCELLED' END,
          issued_at=CASE WHEN #{result}='APPROVED' THEN CURRENT_TIMESTAMP(6) ELSE NULL END,
          approval_state=#{result},approval_delivery_id=#{delivery},
          updated_by=NULL,updated_at=CURRENT_TIMESTAMP(6)
      WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND created_by=UUID_TO_BIN(#{actor})
        AND version=#{version} AND approval_instance_id=#{instance}
        AND approval_state='SUBMITTED' AND status='DRAFT' AND approval_delivery_id IS NULL
      """)
  int finish(@Param("tenant") String tenant,@Param("id") String id,@Param("actor") String actor,
      @Param("version") long version,@Param("delivery") String delivery,@Param("instance") String instance,
      @Param("result") String result);
}
