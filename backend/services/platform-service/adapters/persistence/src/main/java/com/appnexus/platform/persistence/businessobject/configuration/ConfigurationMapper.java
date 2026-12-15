package com.appnexus.platform.persistence.businessobject.configuration;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;
import com.appnexus.persistence.mybatis.PlatformScoped;

/** 平台对象配置固定 SQL 映射；不接收 SQL 或列名，锁、版本与审计复用用例事务。 */
@Mapper
@PlatformScoped(tables={"platform_outbox","business_object_action_batch","platform_event_delivery_attempt","business_object_operation_plan","business_object_action_job","platform_event_delivery","business_object_creation_plan","business_object_extension","business_object_link_run","business_object_extension_value","business_object_audit","business_object_configuration","business_object_configuration_version","business_object_entry_control_audit","business_object_page_relationships","business_object_resolution","business_object_tenant_grant","business_object_type"})
public interface ConfigurationMapper extends com.appnexus.platform.authorization.DataAccessDeclaration.Executor {
  /** 已授权行的只读审计投影。数据库会话统一为 UTC，历史未知值保持空。 */
  String AUDIT_COLUMNS = "BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,"
      + "BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt";

 /** @return 由原权限用例和该适配器的固定数据边界共同约束的资源编码 */
 @Override default java.util.Set<String> enforcedResources(){return java.util.Set.of("business.object.catalog", "business.object.configuration");}
  /**
   * typeEnabled 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT COALESCE(MAX(enabled),FALSE) FROM business_object_type WHERE object_type=#{type}")
  Boolean typeEnabled(@Param("type") String type);

  /**
   * publishedConfiguration 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT published FROM business_object_configuration WHERE tenant_id=#{tenant} AND object_type=#{type} AND published_version>0")
  List<Map<String, Object>> publishedConfiguration(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * typeState 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT enabled,revision FROM business_object_type WHERE object_type=#{type}")
  List<Map<String, Object>> typeState(@Param("type") String type);

  /**
   * pageRelationshipState 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT revision,relationships FROM business_object_page_relationships WHERE object_type=#{type}")
  List<Map<String, Object>> pageRelationshipState(@Param("type") String type);

  /**
   * createPageRelationships 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @param relationships 已通过用例校验的页面关系 JSON
   * @param disabled 已通过用例校验的禁用操作 JSON
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT IGNORE INTO business_object_page_relationships(object_type,relationships,disabled_operations,updated_by) VALUES(#{type},#{relationships},#{disabled},#{actor})")
  int createPageRelationships(@Param("type") String type, @Param("relationships") String relationships, @Param("disabled") String disabled, @Param("actor") String actor);

  /**
   * updatePageRelationships 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param relationships 已通过用例校验的页面关系 JSON
   * @param disabled 已通过用例校验的禁用操作 JSON
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param type 已登记业务对象类型编码，不是表名
   * @param revision 期望修订号，用于 CAS 并发检查
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Update("UPDATE business_object_page_relationships SET relationships=#{relationships},disabled_operations=#{disabled},updated_by=#{actor},revision=revision+1 WHERE object_type=#{type} AND revision=#{revision}")
  int updatePageRelationships(@Param("relationships") String relationships, @Param("disabled") String disabled, @Param("actor") String actor, @Param("type") String type, @Param("revision") long revision);

  /**
   * appendEntryControl 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @param operation 已登记业务操作编码
   * @param enabled 启用状态；false 不影响历史回执
   * @param reason 操作原因，不得记录凭据或业务敏感原文
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT INTO business_object_entry_control_audit(object_type,operation_id,enabled,reason,actor) VALUES(#{type},#{operation},#{enabled},#{reason},#{actor})")
  int appendEntryControl(@Param("type") String type, @Param("operation") String operation, @Param("enabled") boolean enabled, @Param("reason") String reason, @Param("actor") String actor);

  /**
   * disabledOperations 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT disabled_operations FROM business_object_page_relationships WHERE object_type=#{type}")
  List<Map<String, Object>> disabledOperations(@Param("type") String type);

  /**
   * ensureType 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param type 已登记业务对象类型编码，不是表名
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT IGNORE INTO business_object_type(object_type) VALUES(#{type})")
  int ensureType(@Param("type") String type);

  /**
   * updateTypeState 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param enabled 启用状态；false 不影响历史回执
   * @param type 已登记业务对象类型编码，不是表名
   * @param revision 期望修订号，用于 CAS 并发检查
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Update("UPDATE business_object_type SET enabled=#{enabled},revision=revision+1 WHERE object_type=#{type} AND revision=#{revision}")
  int updateTypeState(@Param("enabled") boolean enabled, @Param("type") String type, @Param("revision") long revision);

  /**
   * 统计所有对象的有效租户授权数量（仅 enabled=TRUE），供平台目录列表展示，不读取租户明细或配置正文。
   * @param actor 来自平台认证上下文的账号 UUID，供统一平台权限门禁校验
   * @return 每行包含 objectType 与 grantCount 的只读聚合结果
   */
  @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="business.object.catalog:manage")
  @Select("SELECT object_type AS objectType, COUNT(*) AS grantCount FROM business_object_tenant_grant WHERE enabled=TRUE AND #{actor} IS NOT NULL GROUP BY object_type")
  List<Map<String, Object>> activeGrantCounts(@Param("actor") String actor);

  /**
   * 批量读取平台已落库的页面入口禁用清单，供平台目录列表统计停用入口数。
   * @param actor 来自平台认证上下文的账号 UUID，供统一平台权限门禁校验
   * @return 每行包含 objectType 与 disabledOperations 的只读快照
   */
  @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="business.object.catalog:manage")
  @Select("SELECT object_type AS objectType, disabled_operations AS disabledOperations FROM business_object_page_relationships WHERE #{actor} IS NOT NULL")
  List<Map<String, Object>> allDisabledOperations(@Param("actor") String actor);

  /**
   * 批量读取当前可信租户全部对象的绑定草稿与已发布快照摘要，仅用于租户工作台列表状态汇总。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @return 每行包含 objectType、revision、publishedVersion、draft、published 的只读映射
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"tenant"},serviceRead=true)
  @Select("SELECT object_type AS objectType, revision, published_version AS publishedVersion, draft, published FROM business_object_configuration WHERE tenant_id=#{tenant}")
  List<Map<String, Object>> tenantConfigurations(@Param("tenant") String tenant);

  /**
   * 批量读取当前可信租户各对象最新修订的同步创建编排启停状态。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @return 每行包含 objectType、enabled、targetType 的只读映射
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"tenant"},serviceRead=true)
  @Select("""
    SELECT p.object_type AS objectType, p.enabled, p.target_type AS targetType
    FROM business_object_creation_plan p
    JOIN (
      SELECT object_type, MAX(revision) AS max_rev
      FROM business_object_creation_plan
      WHERE tenant_id=UUID_TO_BIN(#{tenant})
      GROUP BY object_type
    ) latest ON p.object_type=latest.object_type AND p.revision=latest.max_rev
    WHERE p.tenant_id=UUID_TO_BIN(#{tenant})
    """)
  List<Map<String, Object>> tenantLatestCreations(@Param("tenant") String tenant);

  /**
   * 批量读取当前可信租户各对象的扩展字段与协作开关（_link）摘要，不读取业务单据属性值。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @return 每行包含 objectType、fieldKey、fieldType 的只读映射
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"tenant"},serviceRead=true)
  @Select("SELECT object_type AS objectType, field_key AS fieldKey, field_type AS fieldType FROM business_object_extension WHERE tenant_id=UUID_TO_BIN(#{tenant})")
  List<Map<String, Object>> tenantExtensionSummaries(@Param("tenant") String tenant);

  /**
   * 批量读取当前可信租户各对象各触发操作最新修订的并行编排快照。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @return 每行包含 objectType、sourceOp、snapshot 的只读映射
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"tenant"},serviceRead=true)
  @Select("""
    SELECT p.source_type AS objectType, p.source_op AS sourceOp, CAST(p.plan_json AS CHAR) AS snapshot
    FROM business_object_operation_plan p
    JOIN (
      SELECT source_type, source_op, MAX(revision) AS max_rev
      FROM business_object_operation_plan
      WHERE tenant_id=UUID_TO_BIN(#{tenant})
      GROUP BY source_type, source_op
    ) latest ON p.source_type=latest.source_type AND p.source_op=latest.source_op AND p.revision=latest.max_rev
    WHERE p.tenant_id=UUID_TO_BIN(#{tenant})
    """)
  List<Map<String, Object>> tenantLatestOperationPlans(@Param("tenant") String tenant);

  /**
   * 查询平台对象的租户授权及只读审计信息，不读取租户配置正文。
   * @param actor 来自平台认证上下文的账号 UUID，供统一权限门禁核验
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="business.object.catalog:manage")
  @Select("SELECT tenant_id,enabled," + AUDIT_COLUMNS + " FROM business_object_tenant_grant WHERE object_type=#{type} AND #{actor} IS NOT NULL ORDER BY tenant_id")
  List<Map<String, Object>> tenantGrants(@Param("actor") String actor, @Param("type") String type);

  /**
   * saveTenantGrant 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @param enabled 启用状态；false 不影响历史回执
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT INTO business_object_tenant_grant(tenant_id,object_type,enabled) VALUES(#{tenant},#{type},#{enabled}) ON DUPLICATE KEY UPDATE enabled=VALUES(enabled)")
  int saveTenantGrant(@Param("tenant") String tenant, @Param("type") String type, @Param("enabled") boolean enabled);

  /**
   * configuration 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("SELECT revision,published_version,draft," + AUDIT_COLUMNS + " FROM business_object_configuration WHERE tenant_id=#{tenant} AND object_type=#{type}")
  List<Map<String, Object>> configuration(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * createDraft 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @param draft 通过用例校验的配置草稿 JSON
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT IGNORE INTO business_object_configuration(tenant_id,object_type,draft) VALUES(#{tenant},#{type},#{draft})")
  int createDraft(@Param("tenant") String tenant, @Param("type") String type, @Param("draft") String draft);

  /**
   * updateDraft 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param draft 通过用例校验的配置草稿 JSON
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @param revision 期望修订号，用于 CAS 并发检查
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Update("UPDATE business_object_configuration SET draft=#{draft},revision=revision+1 WHERE tenant_id=#{tenant} AND object_type=#{type} AND revision=#{revision}")
  int updateDraft(@Param("draft") String draft, @Param("tenant") String tenant, @Param("type") String type, @Param("revision") long revision);

  /**
   * lockConfiguration 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT * FROM business_object_configuration WHERE tenant_id=#{tenant} AND object_type=#{type} FOR UPDATE")
  List<Map<String, Object>> lockConfiguration(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * appendConfigurationVersion 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @param version 配置或规则版本，沿用调用用例的版本检查
   * @param descriptorVersion 代码声明版本，用于配置兼容性验证
   * @param bindings 已校验的不可变绑定 JSON 快照
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT INTO business_object_configuration_version(tenant_id,object_type,version,descriptor_version,bindings,actor) VALUES(#{tenant},#{type},#{version},#{descriptorVersion},#{bindings},#{actor})")
  int appendConfigurationVersion(@Param("tenant") String tenant, @Param("type") String type, @Param("version") int version, @Param("descriptorVersion") int descriptorVersion, @Param("bindings") String bindings, @Param("actor") String actor);

  /**
   * publishConfiguration 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param draft 通过用例校验的配置草稿 JSON
   * @param published 已校验的配置发布 JSON 快照
   * @param version 配置或规则版本，沿用调用用例的版本检查
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Update("UPDATE business_object_configuration SET draft=#{draft},published=#{published},published_version=#{version},revision=revision+1 WHERE tenant_id=#{tenant} AND object_type=#{type}")
  int publishConfiguration(@Param("draft") String draft, @Param("published") String published, @Param("version") int version, @Param("tenant") String tenant, @Param("type") String type);

  /**
   * resolutionByRequest 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param request 当前账号与租户内的幂等请求 UUID
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT * FROM business_object_resolution WHERE tenant_id=#{tenant} AND actor=#{actor} AND request_key=#{request}")
  List<Map<String, Object>> resolutionByRequest(@Param("tenant") String tenant, @Param("actor") String actor, @Param("request") String request);

  /**
   * sharePublishedConfiguration 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT published,published_version FROM business_object_configuration WHERE tenant_id=#{tenant} AND object_type=#{type} AND published_version>0 FOR SHARE")
  List<Map<String, Object>> sharePublishedConfiguration(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * configurationVersions 读取最近 20 条不可变发布快照，供历史对比与恢复草稿。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 按版本号倒序的历史快照行
   */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("SELECT version,descriptor_version AS descriptorVersion,bindings," + AUDIT_COLUMNS + " FROM business_object_configuration_version WHERE tenant_id=#{tenant} AND object_type=#{type} ORDER BY version DESC LIMIT 20")
  List<Map<String, Object>> configurationVersions(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * descriptorVersion 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @param version 配置或规则版本，沿用调用用例的版本检查
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT descriptor_version FROM business_object_configuration_version WHERE tenant_id=#{tenant} AND object_type=#{type} AND version=#{version}")
  Integer descriptorVersion(@Param("tenant") String tenant, @Param("type") String type, @Param("version") Object version);

  /**
   * createResolution 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param id 服务端生成或已校验的记录 UUID
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param request 当前账号与租户内的幂等请求 UUID
   * @param type 已登记业务对象类型编码，不是表名
   * @param object 已授权业务记录标识，不作为动态表名
   * @param basis 业务依据版本，沿用聚合版本协议
   * @param version 配置或规则版本，沿用调用用例的版本检查
   * @param definition 已发布专业流程定义标识
   * @param definitionVersion 已发布流程版本；非工作流按契约允许 null
   * @param facts 已授权投影的业务事实 JSON，不接受客户端自报事实
   * @param operation 已登记业务操作编码
   * @param service 受控专业服务编码
   * @param scene 已声明打印场景编码，非打印允许 null
   * @param contract 已声明数据契约编码，按专业能力可空
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT IGNORE INTO business_object_resolution(id,tenant_id,actor,request_key,object_type,object_id,basis_version,configuration_version,definition_id,definition_version,facts,operation_code,service,scene_code,data_contract) VALUES(#{id},#{tenant},#{actor},#{request},#{type},#{object},#{basis},#{version},#{definition},#{definitionVersion},#{facts},#{operation},#{service},#{scene},#{contract})")
  int createResolution(@Param("id") String id, @Param("tenant") String tenant, @Param("actor") String actor, @Param("request") String request, @Param("type") String type, @Param("object") String object, @Param("basis") long basis, @Param("version") Object version, @Param("definition") String definition, @Param("definitionVersion") Integer definitionVersion, @Param("facts") String facts, @Param("operation") String operation, @Param("service") String service, @Param("scene") String scene, @Param("contract") String contract);

  /**
   * requiredResolutionByRequest 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param request 当前账号与租户内的幂等请求 UUID
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT * FROM business_object_resolution WHERE tenant_id=#{tenant} AND actor=#{actor} AND request_key=#{request}")
  Map<String, Object> requiredResolutionByRequest(@Param("tenant") String tenant, @Param("actor") String actor, @Param("request") String request);

  /**
   * publishedConfigurationState 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT published,published_version FROM business_object_configuration WHERE tenant_id=#{tenant} AND object_type=#{type} AND published_version>0")
  List<Map<String, Object>> publishedConfigurationState(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * resolutionById 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param id 服务端生成或已校验的记录 UUID
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT * FROM business_object_resolution WHERE tenant_id=#{tenant} AND actor=#{actor} AND id=#{id}")
  List<Map<String, Object>> resolutionById(@Param("tenant") String tenant, @Param("actor") String actor, @Param("id") String id);

  /**
   * tenantGranted 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param type 已登记业务对象类型编码，不是表名
   * @return 原存储契约定义的查询结果；范围与字段保护由用例执行
   */
  @Select("SELECT EXISTS(SELECT 1 FROM business_object_tenant_grant WHERE tenant_id=#{tenant} AND object_type=#{type} AND enabled=TRUE)")
  Boolean tenantGranted(@Param("tenant") String tenant, @Param("type") String type);

  /**
   * appendAudit 对应原配置存储契约；平台配置范围由用例校验，所有值参数绑定。
   * @param tenant 服务端可信租户 UUID，不可由页面自报覆盖
   * @param actor 可信账号 UUID；系统执行按原契约允许空值
   * @param type 已登记业务对象类型编码，不是表名
   * @param action 受控审计动作编码
   * @return 受影响行数；由调用方复核冲突及回滚
   */
  @Insert("INSERT INTO business_object_audit(tenant_id,actor,object_type,action) VALUES(#{tenant},#{actor},#{type},#{action})")
  int appendAudit(@Param("tenant") String tenant, @Param("actor") String actor, @Param("type") String type, @Param("action") String action);
  /** 按租户读取对象字段及单一目标开关，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("SELECT field_key AS fieldKey,field_type AS fieldType,label,revision,BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt FROM business_object_extension WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} ORDER BY field_key")
  List<Map<String,Object>> studioFields(@Param("tenant") String tenant, @Param("type") String type);
  /** 锁定指定定义以复核修订号，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("SELECT field_type AS fieldType,label,revision FROM business_object_extension WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} AND field_key=#{key} FOR UPDATE")
  List<Map<String,Object>> lockExtension(@Param("tenant") String tenant, @Param("type") String type, @Param("key") String key);
  /** 首次登记不可变字段或协作开关，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=false)
  @Insert("INSERT INTO business_object_extension(id,tenant_id,object_type,field_key,field_type,label,created_by,updated_by) VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},#{key},#{kind},#{label},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
  int addExtension(@Param("tenant") String tenant, @Param("type") String type, @Param("key") String key, @Param("kind") String kind, @Param("label") String label, @Param("actor") String actor);
  /** 按修订号修改协作开关，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=false)
  @Update("UPDATE business_object_extension SET field_type=#{kind},label=#{label},revision=revision+1,updated_by=UUID_TO_BIN(#{actor}) WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} AND field_key='_link' AND revision=#{revision}")
  int changeLink(@Param("label") String label,@Param("tenant") String tenant, @Param("type") String type, @Param("kind") String kind, @Param("actor") String actor, @Param("revision") long revision);
  /** 读取最近五十条脱敏结果，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("SELECT BIN_TO_UUID(request_id) AS requestId,target_operation AS targetOperation,result_code AS resultCode,link_revision AS revision,BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt FROM business_object_link_run WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} ORDER BY created_at DESC,id DESC LIMIT 50")
  List<Map<String,Object>> studioRuns(@Param("tenant") String tenant, @Param("type") String type);
  /** 按请求键和结果登记运行结果，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=false)
  @Insert("INSERT INTO business_object_link_run(id,tenant_id,object_type,request_id,target_operation,link_revision,result_code,created_by,updated_by) VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},UUID_TO_BIN(#{request}),#{operation},#{revision},#{result},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})) ON DUPLICATE KEY UPDATE id=id")
  int recordRun(@Param("tenant") String tenant, @Param("type") String type, @Param("request") String request, @Param("operation") String operation, @Param("revision") long revision, @Param("result") String result, @Param("actor") String actor);
  /** 按已授权主键查询业务补充属性，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type","record"},serviceRead=true)
  @Select("SELECT field_key AS fieldKey,field_value AS fieldValue,revision,BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt FROM business_object_extension_value WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} AND record_id=UUID_TO_BIN(#{record})")
  List<Map<String,Object>> extensionValues(@Param("tenant") String tenant, @Param("type") String type, @Param("record") String record);
  /** 写入首次扩展属性，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type","record"},serviceRead=false)
  @Insert("INSERT INTO business_object_extension_value(id,tenant_id,object_type,record_id,field_key,field_value,created_by,updated_by) VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},UUID_TO_BIN(#{record}),#{key},#{value},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
  int addValue(@Param("tenant") String tenant, @Param("type") String type, @Param("record") String record, @Param("key") String key, @Param("value") String value, @Param("actor") String actor);
  /** 按修订号修改独立补充属性，租户与账号来自认证上下文，写入加入调用事务。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type","record"},serviceRead=false)
  @Update("UPDATE business_object_extension_value SET field_value=#{value},updated_by=UUID_TO_BIN(#{actor}),revision=revision+1 WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} AND record_id=UUID_TO_BIN(#{record}) AND field_key=#{key} AND revision=#{revision}")
  int changeValue(@Param("tenant") String tenant, @Param("type") String type, @Param("record") String record, @Param("key") String key, @Param("value") String value, @Param("actor") String actor, @Param("revision") long revision);

  /** 只读扩展字段定义，过滤内部保留键；许可和 SQL 同时限定角色管理租户。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="organization.permission:grant",serviceKeys={"tenant"},serviceRead=true)
  @Select("SELECT object_type AS objectType,field_key AS fieldKey,label FROM business_object_extension WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND LEFT(field_key,4)='ext_' ORDER BY object_type,field_key")
  List<Map<String,Object>> fieldMetadata(@Param("tenant") String tenant);

  /** 补充属性写入前按主键当前读，等待并发事务后不能继续使用早期权限快照的旧值。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type","record"},serviceRead=true)
  @Select("SELECT revision FROM business_object_extension_value WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type} AND record_id=UUID_TO_BIN(#{record}) AND field_key=#{key} FOR UPDATE")
  Long lockValueRevision(@Param("tenant") String tenant,@Param("type") String type,@Param("record") String record,@Param("key") String key);

  /** 固定租户和来源的版本快照，发布时锁住最新结果，缺省只取最近十条供追踪。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("""
    <script>
    SELECT revision,enabled,target_type AS target,source_version AS sourceVersion,target_version AS targetVersion,
           CAST(mapping_json AS CHAR) AS mapping,code_suffix AS codeSuffix,name_suffix AS nameSuffix,
           BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt
    FROM business_object_creation_plan WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type}
    ORDER BY revision DESC LIMIT 10 <if test="lock">FOR UPDATE</if>
    </script>
    """)
  List<Map<String,Object>> creationHistory(@Param("tenant") String tenant,@Param("type") String type,@Param("lock") boolean lock);

  /** 业务事件在同一事务当前读，撤销或停用后不回退上一版。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:created",serviceKeys={"type"},serviceRead=true)
  @Select("""
    SELECT revision,enabled,target_type AS target,source_version AS sourceVersion,target_version AS targetVersion,
           CAST(mapping_json AS CHAR) AS mapping,code_suffix AS codeSuffix,name_suffix AS nameSuffix
    FROM business_object_creation_plan WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND object_type=#{type}
    ORDER BY revision DESC LIMIT 1 FOR SHARE
    """)
  List<Map<String,Object>> liveCreation(@Param("tenant") String tenant,@Param("type") String type);

  /** 使用固定列写入校验后的快照，租户和账号不可由管理请求填充。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"})
  @Insert("""
    INSERT INTO business_object_creation_plan(id,tenant_id,object_type,revision,enabled,target_type,
      source_version,target_version,mapping_json,code_suffix,name_suffix,created_by,updated_by)
    VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},#{rule.revision},#{rule.enabled},#{rule.target},
      #{rule.sourceVersion},#{rule.targetVersion},#{json},#{rule.codeSuffix},#{rule.nameSuffix},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
    """)
  int insertCreation(@Param("tenant") String tenant,@Param("type") String type,@Param("actor") String actor,
      @Param("rule") com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule rule,@Param("json") String json);

  /** 复用脱敏运行日志，按来源真实 UUID、操作和当前账号签发事务许可。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:created",serviceKeys={"type","record","operation","actor"})
  @Insert("""
    INSERT INTO business_object_link_run(id,tenant_id,object_type,request_id,target_operation,link_revision,result_code,created_by,updated_by)
    VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},UUID_TO_BIN(#{record}),#{operation},#{revision},#{result},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
    """)
  int appendCreationRun(@Param("tenant") String tenant,@Param("type") String type,@Param("record") String record,
      @Param("operation") String operation,@Param("actor") String actor,@Param("revision") long revision,@Param("result") String result);

  /** 以授权管理域读取当前规则，发布时由唯一索引拒绝并发版本。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("""
    SELECT CAST(plan_json AS CHAR) AS snapshot,BIN_TO_UUID(created_by) AS createdBy,created_at AS createdAt,
           BIN_TO_UUID(updated_by) AS updatedBy,updated_at AS updatedAt
    FROM business_object_operation_plan WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND source_type=#{type}
      AND source_op=#{op} ORDER BY revision DESC LIMIT 1
    """)
  Map<String,Object> operationPlan(@Param("tenant") String tenant,@Param("type") String type,@Param("op") String op);

  /** 只追加版本；平台生成 UUID 并绑定真实操作者。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"})
  @Insert("""
    INSERT INTO business_object_operation_plan(id,tenant_id,source_type,source_op,revision,plan_json,created_by,updated_by)
    VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{tenant}),#{type},#{op},#{revision},#{json},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
    """)
  int appendOperation(@Param("tenant") String tenant,@Param("type") String type,@Param("op") String op,
      @Param("revision") long revision,@Param("json") String json,@Param("actor") String actor);

  /** 只读执行端当前规则；在消费及入队事务中固定发布版本。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"type","op"},serviceRead=true)
  @Select("""
    SELECT CAST(plan_json AS CHAR) AS snapshot FROM business_object_operation_plan
    WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND source_type=#{type} AND source_op=#{op} ORDER BY revision DESC LIMIT 1 FOR SHARE
    """)
  Map<String,Object> livePlan(@Param("tenant") String tenant,@Param("type") String type,@Param("op") String op);

  /** 事件与分支记录在同一个来源事务中写入。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"id","event"})
  @Insert("""
    INSERT INTO business_object_action_job(id,tenant_id,event_id,actor_id,member_id,source_type,source_op,source_id,
      source_version,revision,branch_key,target_type,target_op,trace_id,batch_id,parent_event_id,stage_no,undo_enabled,created_by,updated_by)
    VALUES(UUID_TO_BIN(#{id}),UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{event}),UUID_TO_BIN(#{job.actor}),
      UUID_TO_BIN(#{job.member}),#{job.type},#{job.op},UUID_TO_BIN(#{job.record}),#{job.version},#{job.revision},
      #{job.slot},#{job.target},#{job.action},UUID_TO_BIN(#{job.trace}),UUID_TO_BIN(#{job.batch}),
      UUID_TO_BIN(#{job.parent}),#{job.stage},#{job.undo},UUID_TO_BIN(#{job.actor}),UUID_TO_BIN(#{job.actor}))
    """)
  int enqueueAction(@Param("tenant") String tenant,@Param("id") String id,@Param("event") String event,
      @Param("job") com.appnexus.platform.businessobject.port.ConfigurationStore.Job job);

  /** 同时绑定租户、事件与任务主键；已确认任务不可再次修改。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"id","event"})
  @Select("""
    SELECT BIN_TO_UUID(actor_id) AS actor,BIN_TO_UUID(member_id) AS member,source_type AS sourceType,
      source_op AS sourceOp,BIN_TO_UUID(source_id) AS sourceId,source_version AS sourceVersion,revision,
      branch_key AS branchKey,target_type AS targetType,target_op AS targetOp,result_code AS resultCode,
      BIN_TO_UUID(trace_id) AS traceId,BIN_TO_UUID(batch_id) AS batchId,BIN_TO_UUID(parent_event_id) AS parentEvent,stage_no AS stageNo
    FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id})
      AND event_id=UUID_TO_BIN(#{event}) FOR UPDATE
    """)
  Map<String,Object> lockAction(@Param("tenant") String tenant,@Param("id") String id,@Param("event") String event);

  /** 只使用已成功写入的同一来源、同一分支及目标对象的行标识，不允许按名称猜测。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"id","event"})
  @Select("""
    SELECT BIN_TO_UUID(p.target_id) AS targetId,p.target_version AS targetVersion,p.source_version AS sourceVersion
    FROM business_object_action_job j JOIN business_object_action_job p ON p.tenant_id=j.tenant_id
      AND p.source_type=j.source_type AND p.source_id=j.source_id AND p.branch_key=j.branch_key
      AND p.target_type=j.target_type AND p.result_code='SUCCESS'
    WHERE j.tenant_id=UUID_TO_BIN(#{tenant}) AND j.id=UUID_TO_BIN(#{id}) AND j.event_id=UUID_TO_BIN(#{event})
    ORDER BY p.source_version DESC LIMIT 1
    """)
  Map<String,Object> previousAction(@Param("tenant") String tenant,@Param("id") String id,@Param("event") String event);

  /** 与目标写入同事务确认结果。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"id","event"})
  @Update("""
    UPDATE business_object_action_job SET result_code=#{result},target_id=UUID_TO_BIN(#{target}),
      target_version=#{version},updated_by=actor_id,updated_at=CURRENT_TIMESTAMP(6)
    WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND event_id=UUID_TO_BIN(#{event})
      AND result_code='QUEUED'
    """)
  int completeAction(@Param("tenant") String tenant,@Param("id") String id,@Param("event") String event,
      @Param("result") String result,@Param("target") String target,@Param("version") Long version);

  /** 仅显示当前对象最近 50 个分支及真实投递状态，隐藏源值、目标值和异常原文。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("""
    SELECT BIN_TO_UUID(j.trace_id) AS traceId,j.stage_no AS stageNo,BIN_TO_UUID(j.event_id) AS eventId,j.source_op AS sourceOp,j.branch_key AS branchKey,j.revision,
      j.target_type AS targetType,j.target_op AS targetOp,IF(j.result_code='QUEUED',d.status,j.result_code) AS resultCode,
      d.total_attempts AS attempts,BIN_TO_UUID(j.created_by) AS createdBy,j.created_at AS createdAt,
      BIN_TO_UUID(j.updated_by) AS updatedBy,j.updated_at AS updatedAt
    FROM business_object_action_job j JOIN platform_event_delivery d ON d.tenant_id=j.tenant_id AND d.event_id=j.event_id
    WHERE j.tenant_id=UUID_TO_BIN(#{tenant}) AND j.source_type=#{type} AND d.consumer_id='object-action'
    ORDER BY j.created_at DESC,j.id DESC LIMIT 50
    """)
  List<Map<String,Object>> actionRuns(@Param("tenant") String tenant,@Param("type") String type);

  /** 同一业务事务初始化服务端批次。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"batch"})
  @Insert("""
    INSERT INTO business_object_action_batch(id,tenant_id,trace_id,stage_no,remaining,state,created_by,updated_by)
    VALUES(UUID_TO_BIN(#{batch}),UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{trace}),1,#{count},'RUNNING',UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
    """)
  int startBatch(@Param("tenant") String tenant,@Param("batch") String batch,@Param("trace") String trace,@Param("actor") String actor,@Param("count") int count);

  /** 分支自身 CAS 已通过后才允许扣减。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"batch"})
  @Update("""
    UPDATE business_object_action_batch SET remaining=remaining-1,failed=failed+#{failure},updated_by=NULL
    WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{batch}) AND stage_no=#{stage}
      AND remaining>0 AND state IN ('RUNNING','COMPENSATING')
    """)
  int arrive(@Param("tenant") String tenant,@Param("batch") String batch,@Param("stage") int stage,@Param("failure") int failure);

  /** 当前读避免早期事务快照错误判断最后分支。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"batch"})
  @Select("SELECT remaining,failed FROM business_object_action_batch WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{batch}) FOR UPDATE")
  Map<String,Object> joined(@Param("tenant") String tenant,@Param("batch") String batch);

  /** 上一阶段全部结束才能创建后继，终态保留失败计数。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"batch"})
  @Update("""
    UPDATE business_object_action_batch SET stage_no=#{stage},remaining=#{count},failed=IF(#{count}>0,0,failed),state=#{state},updated_by=NULL
    WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{batch}) AND remaining=0 AND state IN ('RUNNING','COMPENSATING')
    """)
  int advance(@Param("tenant") String tenant,@Param("batch") String batch,@Param("stage") int stage,@Param("count") int count,@Param("state") String state);

  /** 只查本批次显式授权的成功创建；修改、启停及其他批次不能成为候选。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"batch"})
  @Select("""
    SELECT BIN_TO_UUID(event_id) AS originalEvent,target_type AS targetType,branch_key AS branchKey
    FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND batch_id=UUID_TO_BIN(#{batch})
      AND result_code='SUCCESS' AND target_op='create' AND undo_enabled=TRUE ORDER BY stage_no DESC,id FOR SHARE
    """)
  List<Map<String,Object>> undoCandidates(@Param("tenant") String tenant,@Param("batch") String batch);

  /** 补偿必须通过同批次父事件找到授权目标，不接受客户端记录键。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="system.businessobject:dispatch",serviceKeys={"id","event"})
  @Select("""
    SELECT BIN_TO_UUID(p.target_id) AS targetId,p.target_version AS targetVersion,p.branch_key AS branchKey
    FROM business_object_action_job j JOIN business_object_action_job p
      ON j.tenant_id=p.tenant_id AND j.batch_id=p.batch_id AND j.parent_event_id=p.event_id AND j.target_type=p.target_type
    WHERE j.tenant_id=UUID_TO_BIN(#{tenant}) AND j.id=UUID_TO_BIN(#{id}) AND j.event_id=UUID_TO_BIN(#{event})
      AND j.stage_no=0 AND p.target_op='create' AND p.result_code='SUCCESS' AND p.undo_enabled=TRUE
    """)
  Map<String,Object> originalAction(@Param("tenant") String tenant,@Param("id") String id,@Param("event") String event);

  /** 租户和聚合键均来自受控执行路径。只选择投递摘要，禁止返回消息内容及异常原文。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",
      serviceKeys={"type","trace","source","eventType","subject"},serviceRead=true)
  @Select("""
    SELECT d.consumer_id AS consumer,d.status AS state,d.total_attempts AS attempts,d.updated_at AS updatedAt
    FROM platform_outbox o JOIN platform_event_delivery d ON d.tenant_id=o.tenant_id AND d.event_id=o.id
    WHERE o.tenant_id=UUID_TO_BIN(#{tenant}) AND o.event_type=#{eventType} AND o.aggregate_id=#{subject}
      AND EXISTS(SELECT 1 FROM business_object_action_job j WHERE j.tenant_id=o.tenant_id
        AND j.source_type=#{type} AND j.trace_id=UUID_TO_BIN(#{trace}) AND j.source_id=UUID_TO_BIN(#{source}))
    ORDER BY d.updated_at DESC,d.id DESC LIMIT 100
    """)
  List<Map<String,Object>> deliveryReceipts(@Param("tenant") String tenant,@Param("type") String type,
      @Param("trace") String trace,@Param("source") String source,
      @Param("eventType") String eventType,@Param("subject") String subject);

  /** 仅当请求对象本身参与该链路时才可查询，其他节点在用例层再次执行对象授权。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("""
    SELECT BIN_TO_UUID(j.trace_id) AS traceId,BIN_TO_UUID(j.batch_id) AS batchId,BIN_TO_UUID(j.event_id) AS eventId,
      BIN_TO_UUID(j.parent_event_id) AS parentEvent,j.stage_no AS stageNo,j.source_type AS sourceType,j.source_op AS sourceOp,BIN_TO_UUID(j.source_id) AS internalSource,
      j.target_type AS targetType,j.target_op AS targetOp,j.branch_key AS branchKey,j.revision,b.state AS batchState,
      b.remaining,b.failed,IF(j.result_code='QUEUED',d.status,j.result_code) AS resultCode,d.total_attempts AS attempts,
      d.failure_code AS failureCode,j.created_at AS createdAt,j.updated_at AS updatedAt,
      BIN_TO_UUID(j.created_by) AS createdBy,BIN_TO_UUID(j.updated_by) AS updatedBy
    FROM business_object_action_job j JOIN business_object_action_batch b ON j.batch_id=b.id AND j.tenant_id=b.tenant_id
      JOIN platform_event_delivery d ON d.event_id=j.event_id AND d.tenant_id=j.tenant_id AND d.consumer_id='object-action'
    WHERE j.tenant_id=UUID_TO_BIN(#{tenant}) AND j.trace_id=UUID_TO_BIN(#{trace})
      AND EXISTS(SELECT 1 FROM business_object_action_job a WHERE a.tenant_id=j.tenant_id AND a.trace_id=j.trace_id AND a.source_type=#{type})
    ORDER BY j.created_at,j.id
    """)
  List<Map<String,Object>> traceRows(@Param("tenant") String tenant,@Param("type") String type,@Param("trace") String trace);

  /** 通过同租户事件和投递键读取每次尝试的状态与时间，绝不返回失败原文。 */
  @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="business.object.configuration:manage",serviceKeys={"type"},serviceRead=true)
  @Select("""
    SELECT BIN_TO_UUID(j.event_id) AS eventId,a.attempt_no AS attemptNo,a.outcome,a.failure_code AS failureCode,
      a.created_at AS startedAt,a.updated_at AS finishedAt
    FROM business_object_action_job j
    JOIN platform_event_delivery d ON d.event_id=j.event_id AND d.tenant_id=j.tenant_id AND d.consumer_id='object-action'
    JOIN platform_event_delivery_attempt a ON a.delivery_id=d.id AND a.tenant_id=d.tenant_id
    WHERE j.tenant_id=UUID_TO_BIN(#{tenant}) AND j.trace_id=UUID_TO_BIN(#{trace})
      AND EXISTS(SELECT 1 FROM business_object_action_job x WHERE x.tenant_id=j.tenant_id AND x.trace_id=j.trace_id AND x.source_type=#{type})
    ORDER BY a.attempt_no
    """)
  List<Map<String,Object>> traceAttempts(@Param("tenant") String tenant,@Param("type") String type,@Param("trace") String trace);
}
