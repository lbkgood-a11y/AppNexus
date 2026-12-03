package com.appnexus.platform.persistence.configuration;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 定时任务的固定语句，均以同事务许可绑定到一个可信租户或固定的后台扫描范围。 */
@Mapper
@PlatformScoped(tables={"scheduled_task_plan","scheduled_task_execution","scheduled_task_attempt","platform_tenant"})
interface ScheduledTaskMapper extends com.appnexus.contracts.businessobject.BusinessObjects.DataAccessExecutor {
    /** @return 本 Mapper 实际执行固定可信租户范围的资源 */
    @Override
    default java.util.Set<String> enforcedResources() {
        return java.util.Set.of("configuration.scheduledtask");
    }

    String PERMISSION = "system.configuration.scheduledtask:storage";
    String KEY = "system.database-check";
    String KEY_FILTER = " AND #{key}='system.database-check' ";
    String PLAN_WHERE = " WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND target_type='ACTION' AND target_key=#{key} ";
    String PLAN_FIELDS = """
        BIN_TO_UUID(id) id, name, enabled, revision, starts_at startsAt, COALESCE(interval_minutes,0) minutes,
        next_trigger_at nextTriggerAt, BIN_TO_UUID(created_by) createdBy, created_at createdAt,
        BIN_TO_UUID(updated_by) updatedBy, updated_at updatedAt
        """;
    String RUN_FIELDS = """
        BIN_TO_UUID(id) id, trigger_source triggerSource, scheduled_at scheduledAt, status,
        started_at startedAt, finished_at finishedAt, failure_code failureCode, BIN_TO_UUID(created_by) createdBy,
        created_at createdAt, BIN_TO_UUID(updated_by) updatedBy, updated_at updatedAt
        """;
    String RUN_WHERE = " WHERE tenant_id=UUID_TO_BIN(#{tenant}) " + KEY_FILTER;
    String LOCKED_PLAN = "SELECT " + PLAN_FIELDS + " FROM scheduled_task_plan" + PLAN_WHERE + " AND id=UUID_TO_BIN(#{id})";

    /** 行映射保持 UTC 时间点和原始计划修订。 */
    record PlanPo(String id, String name, boolean enabled, long revision, Instant startsAt, int minutes, Instant nextTriggerAt,
                  String createdBy, Instant createdAt, String updatedBy, Instant updatedAt) {}

    /** 执行摘要不投影私有令牌、快照或请求摘要。 */
    record RunPo(String id, String triggerSource, Instant scheduledAt, String status, Instant startedAt,
                 Instant finishedAt, String failureCode, String createdBy, Instant createdAt, String updatedBy, Instant updatedAt) {}

    /** 固定后台扫描返回的候选租户、计划标识。 */
    record KeyPo(String tenant, String id) {}

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT CURRENT_TIMESTAMP(6) FROM platform_tenant WHERE id=UUID_TO_BIN(#{tenant}) AND enabled=TRUE" + KEY_FILTER)
    Instant now(@Param("tenant") String tenant, @Param("key") String key);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT BIN_TO_UUID(id) FROM platform_tenant WHERE id=UUID_TO_BIN(#{tenant}) AND enabled=TRUE" + KEY_FILTER + "FOR UPDATE")
    String lockTenant(@Param("tenant") String tenant, @Param("key") String key);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT " + PLAN_FIELDS + " FROM scheduled_task_plan" + PLAN_WHERE + " ORDER BY created_at DESC,id DESC LIMIT 50 OFFSET #{offset}")
    List<PlanPo> plans(@Param("tenant") String tenant, @Param("key") String key, @Param("offset") int offset);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("""
        SELECT BIN_TO_UUID(p.tenant_id) tenant, BIN_TO_UUID(p.id) id
        FROM scheduled_task_plan p JOIN platform_tenant t ON t.id=p.tenant_id AND t.enabled=TRUE
        WHERE UUID_TO_BIN(#{tenant})=0x00000000000000000000000000000000 AND p.target_key=#{key}
          AND p.enabled=TRUE AND p.next_trigger_at<=CURRENT_TIMESTAMP(6) AND p.target_type='ACTION'
        ORDER BY p.next_trigger_at,p.id LIMIT 50
        """)
    List<KeyPo> due(@Param("tenant") String tenant, @Param("key") String key);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select(LOCKED_PLAN)
    PlanPo plan(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select(LOCKED_PLAN + " FOR UPDATE")
    PlanPo lockPlan(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Insert("""
        INSERT INTO scheduled_task_plan(id,tenant_id,name,target_type,target_key,target_version,parameters,
            trigger_kind,time_zone,starts_at,interval_minutes,timeout_seconds,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{id}),UUID_TO_BIN(#{tenant}),#{name},'ACTION',#{key},1,JSON_OBJECT(),
            IF(#{minutes,jdbcType=INTEGER} IS NULL,'ONCE','INTERVAL'),'UTC',#{start},#{minutes,jdbcType=INTEGER},
            5,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    int insert(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id,
               @Param("actor") String actor, @Param("name") String name, @Param("start") Instant start,
               @Param("minutes") Integer minutes);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Update("""
        UPDATE scheduled_task_plan SET name=#{plan.definition.name},
          trigger_kind=IF(#{minutes,jdbcType=INTEGER} IS NULL,'ONCE','INTERVAL'), starts_at=#{plan.definition.startsAt},
          interval_minutes=#{minutes,jdbcType=INTEGER}, enabled=#{plan.enabled}, revision=#{plan.revision},
          next_trigger_at=#{plan.nextTriggerAt,jdbcType=TIMESTAMP},updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6)
        """ + PLAN_WHERE + " AND id=UUID_TO_BIN(#{id})")
    int save(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id,
             @Param("actor") String actor, @Param("plan") com.appnexus.platform.configuration.ScheduledTaskManagement.Plan plan,
             @Param("minutes") Integer minutes);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Update("UPDATE scheduled_task_plan SET next_trigger_at=#{next,jdbcType=TIMESTAMP}" + PLAN_WHERE + " AND id=UUID_TO_BIN(#{id})")
    int advance(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id, @Param("next") Instant next);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT " + RUN_FIELDS + " FROM scheduled_task_execution" + RUN_WHERE
        + " AND plan_id=UUID_TO_BIN(#{id}) ORDER BY created_at DESC,id DESC LIMIT 50 OFFSET #{offset}")
    List<RunPo> runs(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id, @Param("offset") int offset);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT " + RUN_FIELDS + " FROM scheduled_task_execution" + RUN_WHERE
        + " AND plan_id=UUID_TO_BIN(#{id}) AND requested_by=UUID_TO_BIN(#{actor}) AND request_key=UUID_TO_BIN(#{request})")
    RunPo manualRun(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id,
                   @Param("actor") String actor, @Param("request") String request);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Select("SELECT " + RUN_FIELDS + " FROM scheduled_task_execution" + RUN_WHERE + " AND id=UUID_TO_BIN(#{id})")
    RunPo run(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id);

    /** 执行与尝试均由服务端分配 UUID，原输入仅存受控计划快照。 */
    record ExecutionPo(String id, String planId, long revision, String source, Instant scheduledAt, Instant skippedFrom,
                       String actor, String request, String start, int minutes, String status, Instant checkedAt, String skipCode) {}

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Insert("""
        INSERT INTO scheduled_task_execution(id,tenant_id,plan_id,plan_revision,trigger_source,scheduled_at,skipped_from,
          requested_by,request_key,request_fingerprint,configuration_snapshot,status,started_at,finished_at,failure_code,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{row.id}),UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{row.planId}),#{row.revision},#{row.source},
          #{row.scheduledAt,jdbcType=TIMESTAMP},#{row.skippedFrom,jdbcType=TIMESTAMP},UUID_TO_BIN(#{row.actor,jdbcType=VARCHAR}),
          UUID_TO_BIN(#{row.request,jdbcType=VARCHAR}),IF(#{row.request,jdbcType=VARCHAR} IS NULL,NULL,UNHEX(SHA2(#{row.planId},256))),
          JSON_OBJECT('targetKey',#{key},'targetVersion',1,'startsAt',#{row.start},'intervalMinutes',#{row.minutes}),
          #{row.status},#{row.checkedAt,jdbcType=TIMESTAMP},CURRENT_TIMESTAMP(6),#{row.skipCode,jdbcType=VARCHAR},
          UUID_TO_BIN(#{row.actor,jdbcType=VARCHAR}),UUID_TO_BIN(#{row.actor,jdbcType=VARCHAR}))
        """)
    int insertRun(@Param("tenant") String tenant, @Param("key") String key, @Param("row") ExecutionPo row);

    @GuardedScope(tenant="tenant",serviceOperation="system.configuration.scheduledtask:storage",serviceKeys={"key"})
    @Insert("""
        INSERT INTO scheduled_task_attempt(id,tenant_id,execution_id,attempt_no,retry_source,started_at,finished_at,outcome,created_by,updated_by)
        SELECT UUID_TO_BIN(#{id}),UUID_TO_BIN(#{tenant}),e.id,1,'INITIAL',#{checkedAt},CURRENT_TIMESTAMP(6),
          'SUCCEEDED',UUID_TO_BIN(#{actor,jdbcType=VARCHAR}),UUID_TO_BIN(#{actor,jdbcType=VARCHAR})
        FROM scheduled_task_execution e WHERE e.tenant_id=UUID_TO_BIN(#{tenant}) AND e.id=UUID_TO_BIN(#{execution})
        """ + KEY_FILTER)
    int attempt(@Param("tenant") String tenant, @Param("key") String key, @Param("id") String id,
                @Param("execution") String execution, @Param("checkedAt") Instant checkedAt, @Param("actor") String actor);
}
