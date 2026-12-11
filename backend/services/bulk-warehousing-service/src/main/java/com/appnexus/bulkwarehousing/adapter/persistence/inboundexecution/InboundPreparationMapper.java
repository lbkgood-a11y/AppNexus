package com.appnexus.bulkwarehousing.adapter.persistence.inboundexecution;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import org.apache.ibatis.annotations.*;

/** 到场分支事务内的最小投影。无 HTTP 请求时仅接受统一许可绑定的租户、作业键与待办参数。 */
@Mapper
@PlatformScoped(tables={"bw_inbound_task","bw_inbound_notice","bw_commodity_template","bw_inbound_preparation"})
public interface InboundPreparationMapper {
    /** 只返回允许映射的非敏感引用，不读取车辆信息。 */
    record Facts(String taskNo,String templateCode,String qualityStrategy){}
    /** 锁定当前有效作业，终态通知及跨租户关联不返回。 */
    @GuardedScope(tenant="tenant",serviceOperation="warehousing.inboundtask:create_from_notice",serviceKeys={"task"},serviceRead=true)
    @Select("""
        SELECT t.task_no taskNo,c.template_code templateCode,c.quality_gate_strategy qualityStrategy
        FROM bw_inbound_task t
        JOIN bw_inbound_notice n ON n.tenant_id=t.tenant_id AND n.id=t.notice_id
        JOIN bw_commodity_template c ON c.tenant_id=t.tenant_id AND c.id=t.template_id
        WHERE t.tenant_id=UUID_TO_BIN(#{tenant}) AND t.id=UUID_TO_BIN(#{task}) AND t.status='WORKING'
        AND n.status IN ('ISSUED','RECEIVING') AND c.status='PUBLISHED' FOR SHARE
        """)
    Facts facts(@Param("tenant") String tenant,@Param("task") String task);

    /** 仅在已授权车次锁内写入待办。唯一索引阻止跨分支重复生成。 */
    @GuardedScope(tenant="tenant",serviceOperation="warehousing.inboundtask:create_from_notice",serviceKeys={"task","job","kind","reference","actor"})
    @Insert("""
        INSERT INTO bw_inbound_preparation(id,tenant_id,task_id,kind,reference_code,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{job}),UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{task}),#{kind},#{reference},
               UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    int prepare(@Param("tenant") String tenant,@Param("task") String task,@Param("job") String job,
                @Param("kind") String kind,@Param("reference") String reference,@Param("actor") String actor);

}
