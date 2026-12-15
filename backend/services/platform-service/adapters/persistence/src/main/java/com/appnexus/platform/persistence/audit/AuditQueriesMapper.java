package com.appnexus.platform.persistence.audit;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.audit.AuditQueries.Criteria;
import com.appnexus.platform.audit.AuditRequestContext.Failure;
import com.appnexus.platform.audit.AuditRequestContext.WriteOutcome;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 支持租户固定边界的审计摘要查询和服务端请求关联回填。 */
@Mapper
@PlatformScoped(tables={"platform_administration_audit","tenant_dictionary_audit","tenant_parameter_audit",
    "integration_call_audit","access_authorization_audit","request_failure_audit","write_operation_audit"})
public interface AuditQueriesMapper {
    String ADMIN = "SELECT 'platform' source,CAST(id AS CHAR) event_id,BIN_TO_UUID(actor_account_id) actor,"
        + "action,BIN_TO_UUID(target_id) target,trace_id,response_status status,response_time_ms,occurred_at,IF(trace_id IS NULL,NULL,'COMMITTED') outcome,NULL reason_code "
        + "FROM platform_administration_audit";
    String AUTHORIZATION = "SELECT 'authorization' source,CAST(id AS CHAR) event_id,BIN_TO_UUID(actor_account_id) actor,"
        + "action,BIN_TO_UUID(target_id) target,trace_id,response_status status,response_time_ms,occurred_at,'COMMITTED' outcome,NULL reason_code "
        + "FROM access_authorization_audit";
    String FAILURE = "SELECT 'failure',CAST(id AS CHAR),BIN_TO_UUID(actor_id),action,NULL,trace_id,"
        + "response_status,response_time_ms,occurred_at,outcome,reason_code FROM request_failure_audit";
    String WRITE_OPERATION = "SELECT 'operation',CAST(id AS CHAR),BIN_TO_UUID(actor_id),operation_id,target_id,trace_id,"
        + "response_status,response_time_ms,occurred_at,outcome,reason_code FROM write_operation_audit";
    String TRACE = " AND (#{filter.traceId} IS NULL OR trace_id=#{filter.traceId})";
    String PLATFORM = ADMIN + " WHERE tenant_id IS NULL" + TRACE + " UNION ALL "
        + AUTHORIZATION + " WHERE scope_type='PLATFORM' AND tenant_id IS NULL AND action='ACCOUNT_ROLES_REPLACED'" + TRACE + " UNION ALL "
        + FAILURE + " WHERE tenant_id IS NULL" + TRACE + " UNION ALL "
        + WRITE_OPERATION + " WHERE tenant_id IS NULL" + TRACE;
    String TENANT = ADMIN + " WHERE tenant_id=UUID_TO_BIN(#{tenant})" + TRACE + " UNION ALL "
        + "SELECT 'dictionary',CAST(id AS CHAR),BIN_TO_UUID(actor_account_id),action,BIN_TO_UUID(dictionary_id),"
        + "NULL,NULL,NULL,occurred_at,NULL,NULL FROM tenant_dictionary_audit WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND #{filter.traceId} IS NULL UNION ALL "
        + "SELECT 'parameter',CAST(id AS CHAR),BIN_TO_UUID(actor_id),'PARAMETER_UPDATED',parameter_key,trace_id,"
        + "response_status,response_time_ms,occurred_at,'COMMITTED',NULL FROM tenant_parameter_audit WHERE tenant_id=UUID_TO_BIN(#{tenant})" + TRACE + " UNION ALL "
        + "SELECT 'integration',CAST(id AS CHAR),client_id,operation,NULL,trace_id,status,response_time_ms,occurred_at,NULL,NULL "
        + "FROM integration_call_audit WHERE tenant_id=UUID_TO_BIN(#{tenant})" + TRACE + " UNION ALL "
        + AUTHORIZATION + " WHERE scope_type='TENANT' AND tenant_id=UUID_TO_BIN(#{tenant}) AND action='MEMBER_ROLES_REPLACED'" + TRACE + " UNION ALL "
        + FAILURE + " WHERE tenant_id=UUID_TO_BIN(#{tenant})" + TRACE + " UNION ALL "
        + WRITE_OPERATION + " WHERE tenant_id=UUID_TO_BIN(#{tenant})" + TRACE;
    String FILTERS = ") audit_rows WHERE (#{filter.from} IS NULL OR occurred_at >= #{filter.from})"
        + " AND (#{filter.until} IS NULL OR occurred_at < #{filter.until})"
        + " AND (#{filter.eventActor} IS NULL OR actor=#{filter.eventActor})"
        + " AND (#{filter.action} IS NULL OR action=#{filter.action})"
        + " AND (#{filter.outcome} IS NULL OR (CASE WHEN source='integration' THEN"
        + " CASE WHEN status=0 THEN 'PENDING' WHEN status>=400 THEN 'CALL_FAILED' WHEN status>=100 THEN 'RESPONDED' END"
        + " ELSE outcome END)=#{filter.outcome})";
    String PAGE = FILTERS + " ORDER BY occurred_at DESC,source,event_id DESC LIMIT #{size} OFFSET #{offset}";

    /** @return 白名单平台摘要，编号缺省时包含历史记录 */
    @Select("SELECT * FROM (" + PLATFORM + PAGE)
    List<Map<String,Object>> platform(@Param("size") int size,@Param("offset") long offset,@Param("filter") Criteria filter);

    /** @return 与平台列表相同过滤范围的总数 */
    @Select("SELECT COUNT(*) FROM (" + PLATFORM + FILTERS)
    long platformCount(@Param("filter") Criteria filter);

    /** @return 每个分支独立绑定可信租户、按可选编号查询的摘要 */
    @Select("SELECT * FROM (" + TENANT + PAGE)
    List<Map<String,Object>> tenant(@Param("tenant") String tenant,@Param("size") int size,
        @Param("offset") long offset,@Param("filter") Criteria filter);

    /** @return 与租户列表相同范围的总数 */
    @Select("SELECT COUNT(*) FROM (" + TENANT + FILTERS)
    long tenantCount(@Param("tenant") String tenant,@Param("filter") Criteria filter);

    /** 回填本次合作方请求的耗时，保留原调用状态语义。 */
    @Update("UPDATE integration_call_audit SET response_time_ms=#{elapsedMs} WHERE request_key=UUID_TO_BIN(#{requestKey}) AND response_time_ms IS NULL")
    void completeIntegration(@Param("requestKey") String requestKey,@Param("elapsedMs") long elapsedMs);

    /** 在业务事务提交后关联租户参数事件与 HTTP 响应。 */
    @Update("UPDATE tenant_parameter_audit SET response_time_ms=#{elapsedMs},response_status=#{status} WHERE request_key=UUID_TO_BIN(#{requestKey}) AND response_time_ms IS NULL")
    void completeParameters(@Param("requestKey") String requestKey,@Param("elapsedMs") long elapsedMs,@Param("status") int status);

    /** 在平台管理写事务提交后关联原审计行与 HTTP 响应，已有耗时不覆盖。 */
    @Update("UPDATE platform_administration_audit SET response_time_ms=#{elapsedMs},response_status=#{status} WHERE request_key=UUID_TO_BIN(#{requestKey}) AND response_time_ms IS NULL")
    void completeAdministration(@Param("requestKey") String requestKey,@Param("elapsedMs") long elapsedMs,@Param("status") int status);

    /** 在角色写事务提交后关联授权事件与 HTTP 响应。 */
    @Update("UPDATE access_authorization_audit SET response_time_ms=#{elapsedMs},response_status=#{status} WHERE request_key=UUID_TO_BIN(#{requestKey}) AND response_time_ms IS NULL")
    void completeAuthorization(@Param("requestKey") String requestKey,@Param("elapsedMs") long elapsedMs,@Param("status") int status);

    /**
     * 事务已结束后写入失败事实。若同一请求已有已提交事件，不把传输或响应故障记作业务失败。
     * @param failure 由鉴权入口识别并由请求过滤器完成的同次请求摘要
     * @param tenant 可信租户 UUID；平台操作或代管请求为空
     * @param actor 可信操作者 UUID
     */
    @Insert("""
        INSERT INTO request_failure_audit(tenant_id,actor_id,action,request_key,trace_id,outcome,
            reason_code,response_status,response_time_ms,created_by,updated_by)
        SELECT UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{actor}),#{failure.attempt.operation},
            UUID_TO_BIN(#{failure.requestKey}),#{failure.traceId},#{failure.outcome},
            #{failure.reasonCode},#{failure.status},#{failure.elapsedMs},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        WHERE NOT EXISTS(SELECT 1 FROM tenant_parameter_audit WHERE request_key=UUID_TO_BIN(#{failure.requestKey}))
          AND NOT EXISTS(SELECT 1 FROM access_authorization_audit WHERE request_key=UUID_TO_BIN(#{failure.requestKey}))
        """)
    void appendFailure(@Param("failure") Failure failure,@Param("tenant") String tenant,@Param("actor") String actor);

    /**
     * 在请求完成边界写入统一写操作审计摘要；若同请求已由专用审计表或失败审计表对外呈现，则自动跳过以防重复。
     * @param outcome 经服务端鉴权与路由模板识别的写操作结果
     * @param tenant 可信当前租户 UUID；平台域写操作为空
     * @param actor 服务端认证的操作者账号 UUID
     */
    @GuardedScope(writeOperationAuditAppend = true)
    @Insert("""
        INSERT INTO write_operation_audit(tenant_id,actor_id,operation_id,http_method,route_pattern,target_id,
            request_key,trace_id,outcome,reason_code,response_status,response_time_ms,created_by,updated_by)
        SELECT UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{actor}),#{outcome.operation.operationId},#{outcome.operation.httpMethod},
            #{outcome.operation.routePattern},#{outcome.operation.targetId},UUID_TO_BIN(#{outcome.requestKey}),#{outcome.traceId},
            #{outcome.outcome},#{outcome.reasonCode},#{outcome.status},#{outcome.elapsedMs},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        WHERE NOT EXISTS(SELECT 1 FROM platform_administration_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey}))
          AND NOT EXISTS(SELECT 1 FROM tenant_parameter_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey}))
          AND NOT EXISTS(SELECT 1 FROM access_authorization_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey})
              AND action IN ('ACCOUNT_ROLES_REPLACED','MEMBER_ROLES_REPLACED'))
          AND NOT EXISTS(SELECT 1 FROM integration_call_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey}))
          AND NOT EXISTS(SELECT 1 FROM request_failure_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey}))
          AND NOT EXISTS(SELECT 1 FROM write_operation_audit WHERE request_key=UUID_TO_BIN(#{outcome.requestKey}))
        """)
    void appendWriteOperation(@Param("outcome") WriteOutcome outcome,@Param("tenant") String tenant,@Param("actor") String actor);
}
