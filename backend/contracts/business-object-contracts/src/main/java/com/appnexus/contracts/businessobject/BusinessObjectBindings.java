package com.appnexus.contracts.businessobject;

import java.util.Map;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;

/** 业务侧绑定解析端口；仅受信业务代码调用，不暴露浏览器任意事实解析入口。 */
public interface BusinessObjectBindings {
  /** 页面入口在业务执行前验证平台维护的显式关系；历史异步结果不调用此入口以免中断已运行实例。 */
  void verifyPageOperation(Context context,String objectType,String operationCode,String operationId);
  /** 在平台直达命令校验原平台权限后，再检查对应入口关联。 */
  default void verifyPlatformCommandEntry(Context context,String objectType,String operationCode,String operationId){
    throw new BusinessObjects.Rejection(403,"BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
  }
  /** 可用性查询只用于界面，业务写入口必须再次 verify；仅把关系禁用转换为 false。 */
  default boolean pageOperationAllowed(Context context,String objectType,String operationCode,String operationId){
    try{verifyPageOperation(context,objectType,operationCode,operationId);return true;}
    catch(Rejection e){if("BUSINESS_OBJECT_PAGE_RELATION_DISABLED".equals(e.getMessage()))return false;throw e;}
  }
  /**
   * 按显式行为解析策略；实现须按类型及行为隔离，未知行为失败关闭，不按名称猜测。
   * @param context 认证链建立的租户、操作者与稳定 UUID 请求键，禁止从页面自由传入
   * @param objectType 业务构建登记的业务对象类型，必填
   * @param operationCode 业务声明的稳定行为标识，例如 submit、confirm、cancel
   * @param objectId 已保存业务对象 UUID，不能使用尚未落库的临时标识
   * @param basisVersion 业务依据版本，非负；变更后旧解析不能用于新版本
   * @param facts 业务服务授权重读的非敏感标量，必须符合声明的条件字段，禁止完整业务原文
   * @throws Rejection 未授权、未配置、匹配冲突或同幂等键内容变化时拒绝
   * @return BUSINESS、WORKFLOW 或 PRINT 的固定结果；直接提交没有流程目标
   */
  Resolution resolveOperation(Context context,String objectType,String operationCode,String objectId,long basisVersion,Map<String,String> facts);
  /**
   * 无副作用检查操作配置；不创建解析记录，不执行审批或打印，也不替代业务写入校验。
   * @param context 服务端可信主体
   * @param objectType 已登记对象类型
   * @param operationCode 已登记操作编码
   * @param facts 已授权读取的业务条件事实
   * @return READY 或稳定配置阻断码；基础设施异常继续抛出，不能伪装成未配置
   */
  String configurationStatus(Context context,String objectType,String operationCode,Map<String,String> facts);
  /** 精确启动时复核解析记录与业务重读依据，禁止凭客户端流程标识绕过绑定。 */
  Resolution verify(Context context, String resolutionId, String objectType, String objectId,
      long basisVersion, Map<String,String> facts);
  /** 启动审批前核对当前行为的用途及业务入口，防止跨行为复用同一解析引用。 */
  Resolution verifyApproval(Context context,String resolutionId,String objectType,String objectId,
      long basisVersion,Map<String,String> facts,String purpose,String entry);

  /**
   * 在原单同一事务内交付创建事实。未装配平台时不执行扩展，不提供 HTTP 事件入口。
   * @param context 已授权的创建主体
   * @param type 来源对象编码
   * @param id 服务端创建的记录 UUID
   * @param facts 只有存在已发布规则时才经原读取用例重读
   */
  default void afterCreate(Context context,String type,String id,java.util.function.Supplier<Map<String,String>> facts){}

  /**
   * 仅由真实业务新增事务调用，按当前租户已发布分支派发，禁止从客户端传入主体。
   * @param context 可信办理主体
   * @param type 来源对象编码
   * @param task 新增关联记录标识
   */
  default void dispatchPreparation(Context context,String type,java.util.UUID task){
    throw new UnsupportedOperationException("OBJECT_PREPARATION_UNAVAILABLE");
  }

  /** 保留原到场调用方的兼容入口，统一委托给已注册的事件端口。 */
  default void dispatchArrival(Context context,String type,java.util.UUID task){
    dispatchPreparation(context,type,task);
  }

  /** 原业务写事务完成后、提交前投递事件。记录键和版本必须来自真实写入用例。 */
  default void afterOperation(Context context,String type,String operation,String id,long version){}
}
