package com.appnexus.contracts.workflow;

import java.util.*;

/** 平台公开能力桥接；每次调用复核有效成员，不以流程分配替代身份与强制权限。 */
public interface WorkflowPlatform {
  /** 在原停用事务中检查全部同租户草稿和已生效绑定；未装配时拒绝退役。 */
  default boolean definitionReferenced(WorkflowContext context,String definition){throw new SecurityException("WORKFLOW_REFERENCE_CHECK_UNAVAILABLE");}
  /** 配置目录选项只包含当前租户非敏感名称及标识，不包含联系方式、凭据或业务原文。 */
  record Option(String id, String name) {}

  /** 当前租户可选成员、组织及岗位；实现方必须验证流程查看权限并限定租户，不按名称猜选人规则。 */
  default Map<String, List<Option>> configurationOptions(WorkflowContext context) {
    return Map.of("members", List.of(), "organizations", List.of(), "positions", List.of());
  }

  /** 当前成员有效任职的单据组织，供业务表单选择；不默认开放全租户组织目录。 */
  default List<Option> documentOrganizations(WorkflowContext context) { return List.of(); }
  /** 判断当前可信上下文的功能权限；未知权限或无效成员失败关闭。 */
  boolean allowed(WorkflowContext context, String permission);

  /**
   * 为工作台固定视图签发同事务的只读许可，绑定租户、账号及视图。
   * @param context 服务端认证的租户及账号
   * @param view 本人视图或受运维权限保护的实例视图
   */
  default void authorizeWorkbenchRead(WorkflowContext context, String view) {
    throw new SecurityException("WORKFLOW_READ_AUTHORIZATION_UNAVAILABLE");
  }

  /**
   * 签发经过业务行校验后的同事务写许可。
   * @param context 可信租户与业务主体
   * @param permission 用例实际使用的现有功能权限
   * @param keys SQL 依次绑定的目标记录键
   */
  default void authorizeRecordWrite(WorkflowContext context,String permission,String... keys){
    throw new SecurityException("WORKFLOW_WRITE_AUTHORIZATION_UNAVAILABLE");
  }
  /**
   * 为已经过办理人、候选任职及冻结依据校验的任务签发事务许可。
   * @param context 可信租户及办理账号
   * @param taskId 已验证的引擎任务标识
   */
  default void authorizeTaskWrite(WorkflowContext context,String taskId){
    throw new SecurityException("WORKFLOW_WRITE_AUTHORIZATION_UNAVAILABLE");
  }

  /**
   * 对已通过对象或当前任务准入的审批依据执行统一字段保护，不因任务分配放宽强制隐藏。
   * @param context 当前可信成员；每次办理重新读取限制
   * @param resource 同一对象声明的数据资源
   * @param values 服务端业务原值，禁止来自浏览器或写日志
   * @return 字段白名单投影；必填字段隐藏由审批契约拒绝
   */
  default Map<String,Object> projectData(WorkflowContext context,String resource,Map<String,Object> values){throw new SecurityException("WORKFLOW_FIELD_PROTECTION_UNAVAILABLE");}

  /**
   * 解析当前租户内的有效人员，返回账号标识；必须限定组织及有效任职。
   *
   * @param tenantId 租户标识，必填
   * @param organizationId 单据归属组织，组织选人时必填
   * @param kind MEMBER、LEADER 或 POSITION；不按岗位名称推断负责人
   * @param reference 成员账号或岗位标识；LEADER 时可为空
   * @return 当前有效账号集合，无人返回空集合
   */
  List<String> resolve(String tenantId, String organizationId, String kind, String reference);

  /**
   * 复核具体已选人员是否满足节点选人条件，不能仅凭同账号另一人员的岗位通过。
   * @param context 实际账号与已选人员/组织的可信上下文
   * @param organizationId 单据组织
   * @param kind 节点固定选人类型
   * @param reference 固定账号或岗位引用
   * @return 默认拒绝，真实平台适配必须明确实现人员级判定
   */
  default boolean candidate(WorkflowContext context,String organizationId,String kind,String reference){return false;}
  /** 复核账号在租户内仍为有效成员；用于处理中授权和人员变动恢复。 */
  boolean active(String tenantId, String accountId);
}
