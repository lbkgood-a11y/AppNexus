package com.appnexus.platform.businessobject.port;

import java.util.List;
import java.util.Map;

/**
 * 对象配置输出端口；仅暴露固定业务记录操作，不接受 SQL、表名或跨模块数据库访问。
 * 租户与账号由应用授权后传入；所有写入及锁必须参与同一用例事务。
 * JSON 字符串是原版本化快照，编解码由独立端口完成，不接受客户端任意存储内容。
 */
public interface ConfigurationStore {
  /**
   * 读取对象类型启用状态，未登记返回 false。
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  Boolean typeEnabled(String type);
  /**
   * 读取租户已发布配置，不加锁且不创建记录。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> publishedConfiguration(String tenant, String type);
  /**
   * 读取平台对象启用状态及并发版本。
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> typeState(String type);
  /**
   * 读取平台入口管控并发版本。
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> pageRelationshipState(String type);
  /**
   * 首次创建入口覆盖，冲突返回零行。
   * @param type 已登记业务对象编码
   * @param relationships 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param disabled 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int createPageRelationships(String type, String relationships, String disabled, String actor);
  /**
   * 按版本更新入口覆盖，创建信息保持不变。
   * @param relationships 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param disabled 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param type 已登记业务对象编码
   * @param revision 读取的并发版本，非负；冲突不得覆盖
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int updatePageRelationships(String relationships, String disabled, String actor, String type, long revision);
  /**
   * 追加入口启停原因，与覆盖更新同事务。
   * @param type 已登记业务对象编码
   * @param operation 已登记操作标识或编码，由对应业务入口确定
   * @param enabled 显式启停状态，不替代实际授权
   * @param reason 管控原因，必填且最多 200 字
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int appendEntryControl(String type, String operation, boolean enabled, String reason, String actor);
  /**
   * 读取平台入口禁用集合的持久化快照。
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> disabledOperations(String type);
  /**
   * 确保对象类型记录存在，不覆盖既有状态。
   * @param type 已登记业务对象编码
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int ensureType(String type);
  /**
   * 按版本更新启用状态，冲突返回零行。
   * @param enabled 显式启停状态，不替代实际授权
   * @param type 已登记业务对象编码
   * @param revision 读取的并发版本，非负；冲突不得覆盖
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int updateTypeState(boolean enabled, String type, long revision);
  /**
   * 统计所有对象的当前有效租户授权数量（仅 enabled=TRUE），供平台目录列表汇总展示，不返回租户明细或配置正文。
   * @param actor 已认证平台管理员账号 UUID，供统一平台权限门禁校验
   * @return 业务对象编码到有效授权租户数的映射；缺省返回空映射以兼容简化测试替身
   */
  default Map<String, Integer> activeGrantCounts(String actor) {
    return Map.of();
  }
  /**
   * 批量读取所有对象已落库的平台入口禁用快照，供平台目录列表统计停用入口数量。
   * @param actor 已认证平台管理员账号 UUID，供统一平台权限门禁校验
   * @return 业务对象编码到禁用操作列表 JSON 快照的映射；缺省返回空映射
   */
  default Map<String, Object> allDisabledOperations(String actor) {
    return Map.of();
  }
  /**
   * 为租户业务配置工作台目录汇总签发同事务只读许可，限定当前可信租户。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param allowed 用例层已复核租户管理员身份的断言回调
   */
  default void authorizeTenantCatalog(String tenant, java.util.function.BooleanSupplier allowed) {}
  /**
   * 批量读取当前租户下全部业务对象的绑定草稿与已发布快照摘要，供工作台列表展示配置状态。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @return 每行包含 objectType、revision、publishedVersion、draft、published 的只读映射列表
   */
  default List<Map<String, Object>> tenantConfigurations(String tenant) {
    return List.of();
  }
  /**
   * 批量读取当前租户下各业务对象最新修订的同步创建编排启停状态。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @return 每行包含 objectType、enabled、targetType 的只读映射列表
   */
  default List<Map<String, Object>> tenantLatestCreations(String tenant) {
    return List.of();
  }
  /**
   * 批量读取当前租户下各业务对象的扩展字段与跨对象协作开关（_link）摘要。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @return 每行包含 objectType、fieldKey、fieldType 的只读映射列表
   */
  default List<Map<String, Object>> tenantExtensionSummaries(String tenant) {
    return List.of();
  }
  /**
   * 批量读取当前租户下各业务对象各触发操作最新修订的并行编排快照。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @return 每行包含 objectType、sourceOp、snapshot 的只读映射列表
   */
  default List<Map<String, Object>> tenantLatestOperationPlans(String tenant) {
    return List.of();
  }
  /**
   * 批量读取当前租户下各业务对象的编码器配置数量与启用数量，不读取流水或业务单据。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @return 业务对象编码到汇总计数（total、enabled）的映射；未装配编码模块时返回空映射
   */
  default Map<String, Map<String, Integer>> tenantEncoderSummaries(String tenant) {
    return Map.of();
  }
  /**
   * 读取对象已配置租户授权，不扩展租户资料权限。
   * @param actor 已认证平台账号 UUID
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> tenantGrants(String actor, String type);
  /**
   * 更新指定租户授权，与审计同事务。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @param enabled 显式启停状态，不替代实际授权
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int saveTenantGrant(String tenant, String type, boolean enabled);
  /**
   * 读取租户草稿及发布版本，不隐式初始化。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> configuration(String tenant, String type);
  /**
   * 首次创建租户草稿，冲突返回零行。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @param draft 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int createDraft(String tenant, String type, String draft);
  /**
   * 按版本更新草稿，不发布。
   * @param draft 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @param revision 读取的并发版本，非负；冲突不得覆盖
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int updateDraft(String draft, String tenant, String type, long revision);
  /**
   * 排他锁定配置，必须在用例事务内调用。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> lockConfiguration(String tenant, String type);
  /**
   * 追加不可变发布版本，与发布指针同事务。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @param version 已发布配置版本，按原数据库数值类型传递
   * @param descriptorVersion 代码声明版本，正整数
   * @param bindings 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int appendConfigurationVersion(String tenant, String type, int version, int descriptorVersion, String bindings, String actor);
  /**
   * 推进发布指针，调用方须持有配置排他锁。
   * @param draft 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param published 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param version 已发布配置版本，按原数据库数值类型传递
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int publishConfiguration(String draft, String published, int version, String tenant, String type);
  /**
   * 按可信租户和账号读取幂等解析记录。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param request 服务端验证的幂等请求 UUID
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> resolutionByRequest(String tenant, String actor, String request);
  /**
   * 共享锁固定发布快照，必须在解析事务内调用。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> sharePublishedConfiguration(String tenant, String type);
  /**
   * 读取租户最近已发布的不可变版本快照（最多 20 条，按版本倒序），仅供历史追溯与恢复草稿。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 历史版本记录，默认空列表以兼容未配置历史的测试替身
   */
  default List<Map<String, Object>> configurationVersions(String tenant, String type) {
    return List.of();
  }
  /**
   * 读取已发布配置对应代码契约版本。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @param version 已发布配置版本，按原数据库数值类型传递
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  Integer descriptorVersion(String tenant, String type, Object version);
  /**
   * 插入幂等解析记录，唯一冲突保留原记录供复核。
   * @param id 服务端生成或已授权解析记录 UUID
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param request 服务端验证的幂等请求 UUID
   * @param type 已登记业务对象编码
   * @param object 已授权业务对象 UUID
   * @param basis 业务对象版本，非负
   * @param version 已发布配置版本，按原数据库数值类型传递
   * @param definition 流程定义标识，直接业务或打印允许 null
   * @param definitionVersion 流程发布版本；非工作流服务时为 null
   * @param facts 应用生成的版本化 JSON 快照，不允许任意客户端透传
   * @param operation 已登记操作标识或编码，由对应业务入口确定
   * @param service 已登记能力类别 BUSINESS、WORKFLOW 或 PRINT
   * @param scene 打印场景编码，非打印允许 null
   * @param contract 打印数据契约编码，非打印允许 null
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int createResolution(String id, String tenant, String actor, String request, String type, String object, long basis, Object version, String definition, Integer definitionVersion, String facts, String operation, String service, String scene, String contract);
  /**
   * 重读幂等记录，缺失作为存储异常拒绝。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param request 服务端验证的幂等请求 UUID
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  Map<String, Object> requiredResolutionByRequest(String tenant, String actor, String request);
  /**
   * 只读预检已发布配置及版本，不取得业务写锁。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> publishedConfigurationState(String tenant, String type);
  /**
   * 按可信租户与账号读取解析记录，避免跨主体访问。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param id 服务端生成或已授权解析记录 UUID
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  List<Map<String, Object>> resolutionById(String tenant, String actor, String id);
  /**
   * 读取租户对象授权，不将类型启用状态混入配置维护权。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param type 已登记业务对象编码
   * @return 授权范围内的原始存储快照或标量；查询不产生写入副作用
   */
  Boolean tenantGranted(String tenant, String type);
  /**
   * 追加配置操作审计，与配置变更同事务。
   * @param tenant 已授权可信租户 UUID，不接受客户端覆盖
   * @param actor 可信实际账号 UUID，不能由请求正文指定
   * @param type 已登记业务对象编码
   * @param action 本次配置审计操作编码
   * @return 实际影响行数；零表示冲突或已存在，由用例判定
   */
  int appendAudit(String tenant, String actor, String type, String action);
  /** 按租户读取对象字段及单一目标开关，租户与账号来自认证上下文，写入加入调用事务。 */
  List<Map<String,Object>> studioFields(String tenant, String type);
  /** 锁定指定定义以复核修订号，租户与账号来自认证上下文，写入加入调用事务。 */
  List<Map<String,Object>> lockExtension(String tenant, String type, String key);
  /** 首次登记不可变字段或协作开关，租户与账号来自认证上下文，写入加入调用事务。 */
  int addExtension(String tenant, String type, String key, String kind, String label, String actor);
  /** 按修订号修改协作开关，租户与账号来自认证上下文，写入加入调用事务。 */
  int changeLink(String label,String tenant, String type, String kind, String actor, long revision);
  /** 读取最近五十条脱敏结果，租户与账号来自认证上下文，写入加入调用事务。 */
  List<Map<String,Object>> studioRuns(String tenant, String type);
  /** 按请求键和结果登记运行结果，租户与账号来自认证上下文，写入加入调用事务。 */
  int recordRun(String tenant, String type, String request, String operation, long revision, String result, String actor);
  /** 按已授权主键查询业务补充属性，租户与账号来自认证上下文，写入加入调用事务。 */
  List<Map<String,Object>> extensionValues(String tenant, String type, String record);
  /** 写入首次扩展属性，租户与账号来自认证上下文，写入加入调用事务。 */
  int addValue(String tenant, String type, String record, String key, String value, String actor);
  /** 按修订号修改独立补充属性，租户与账号来自认证上下文，写入加入调用事务。 */
  int changeValue(String tenant, String type, String record, String key, String value, String actor, long revision);

  /** 在当前事务中绑定租户、对象及可选原单的读写许可，权限判断来自统一宿主。 */
  void authorizeStudio(String tenant,String type,String record,boolean write,java.util.function.BooleanSupplier allowed);

  /** 在已授权的原单内锁定字段，返回当前修订号，无值时返回空。 */
  Long lockValueRevision(String tenant,String type,String record,String key);

  /** 读取最近十条发布快照，lock 仅供发布事务使用。 */
  List<Map<String,Object>> creationHistory(String tenant,String type,boolean lock);
  /** 已授权来源创建事务中读取当前版本，不向业务用户开放管理目录。 */
  List<Map<String,Object>> liveCreation(String tenant,String type,java.util.function.BooleanSupplier allowed);
  /** 追加不可变快照，JSON 来自校验后的映射。 */
  int insertCreation(String tenant,String type,String actor,
      com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule rule,String json);
  /** 日志仅保存操作和来源键，不保存字段映射值。 */
  void appendCreationRun(String tenant,String type,String record,String operation,String actor,long revision,
      String result,java.util.function.BooleanSupplier allowed);

  /** 入队只记录真实来源、操作者、版本和目标，不持久化受控原文。 */
  record Job(String actor,String member,String type,String op,String record,long version,long revision,
             String slot,String target,String action,String trace,String batch,String parent,int stage,boolean undo){}
  /** 可信投递三元组，必须由平台消费者提供。 */
  record DeliveryKey(String tenant,String id,String event){}
  /** 已授权管理人员读取单一触发操作的最新版本。 */
  Map<String,Object> operationPlan(String tenant,String type,String op);
  /** 追加不可变配置，修订冲突返回零。 */
  int appendOperation(String tenant,String type,String op,long revision,String json,String actor);
  /** 在业务事务中锁定读取执行规则。 */
  Map<String,Object> livePlan(String tenant,String type,String op,java.util.function.BooleanSupplier allowed);
  /** 原业务事务内写入一条独立 Outbox 投递和对应分支。 */
  void enqueueAction(String tenant,Job job);
  /** 真实消费事务内核验系统操作并锁定分支。 */
  Map<String,Object> lockAction(DeliveryKey key);
  /** 最近一次该分支已完成的真实目标记录。 */
  Map<String,Object> previousAction(DeliveryKey key);
  /** 目标写入与独立确认共用事务。 */
  void completeAction(DeliveryKey key,String result,String target,Long version);
  /** 最近 50 个分支，不含业务原文。 */
  List<Map<String,Object>> actionRuns(String tenant,String type);

  /** 首次命中时创建汇聚批次，计数仅包含实际入队的分支。 */
  void startBatch(String tenant,String batch,String trace,String actor,int remaining);
  /** 任务完成后以批次行锁串行汇聚，只有剩余计数归零的事务可以推进。 */
  Map<String,Object> arrive(DeliveryKey key,String batch,int stage,boolean failed);
  /** 仅由最后完成的分支推进级别或结束批次。 */
  void advance(DeliveryKey key,String batch,int stage,int remaining,String state);
  /** 授权范围内的历史成功创建，补偿时再次读取目标校验版本。 */
  List<Map<String,Object>> undoCandidates(DeliveryKey key,String batch);
  /** 仅在服务端按原成功事件定位补偿目标。 */
  Map<String,Object> originalAction(DeliveryKey key);
  /** 全链路节点及消费尝试，不含字段原值。 */
  List<Map<String,Object>> traceRows(String tenant,String type,String trace);
  /** 从提供方已授权聚合键定位可靠事件实际回执，不允许按任意外部标识检索。 */
  List<Map<String,Object>> deliveryReceipts(String tenant,String type,String trace,String source,String eventType,String subject,java.util.function.BooleanSupplier allowed);
}
