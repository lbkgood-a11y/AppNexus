package com.appnexus.platform.businessobject;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.workflow.*;
import java.util.*;

/** 对象配置公开输入端口；调用方必须提供可信上下文，执行器仍逐请求复核权限、状态与版本。 */
public interface BusinessObjectManagement extends BusinessObjectBindings, InteractionCatalog {
  /**
   * 投影唯一代码声明的交互目录，不创建任何业务任务。
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   */
  List<InteractionContract> contracts();
  /**
   * 在配置管理授权后读取当前操作兼容的打印场景，不授予业务原文读取权。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param code 对象内已登记操作编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  List<com.appnexus.contracts.printing.BusinessPrinting.Scene> scenes(Context c,String type,String code);
  /**
   * 只读诊断发布依赖，不创建解析、流程或打印任务。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  List<Check> readiness(Context c,String type);
  /**
   * 读取对象目录；平台管理与租户维护分别执行真实授权。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param global true 使用平台管理权限，false 使用租户维护权限
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  List<Map<String,Object>> catalog(Context c, boolean global);
  /**
   * 读取实际页面入口与管控版本，未保存覆盖时版本为 -1。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  Map<String,Object> pageRelationships(Context c,String type);
  /**
   * 原子保存入口完整覆盖与操作审计；仅供受控迁移及内部管控。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param revision 读取的并发版本；草稿或入口覆盖首次为 -1，已有记录回传原值
   * @param list 完整目标集合；绑定最多 50 条、每条条件最多 10 项，入口关系最多 100 项
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void savePageRelationships(Context c,String type,long revision,List<PageRelationship> list);
  /**
   * 按版本原子启停新命令入口并追加原因审计，不改变历史实例。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param revision 读取的并发版本；草稿或入口覆盖首次为 -1，已有记录回传原值
   * @param operation 已登记页面操作标识，须与对象及操作匹配
   * @param enabled 是否允许新操作；不能替代授权及业务状态判断
   * @param reason 必填管控原因，1–200 字，不得含凭据或业务正文
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void controlPage(Context c,String type,long revision,String operation,boolean enabled,String reason);
  /**
   * 执行前复核入口关系，撤销管控后旧按钮及旧配置不得绕过。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param code 对象内已登记操作编码
   * @param operation 已登记页面操作标识，须与对象及操作匹配
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void verifyPageOperation(Context c,String type,String code,String operation);
  /**
   * 按版本启停平台对象类型，不自动授权任何租户。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param revision 读取的并发版本；草稿或入口覆盖首次为 -1，已有记录回传原值
   * @param enabled 是否允许新操作；不能替代授权及业务状态判断
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void activate(Context c,String type,long revision,boolean enabled);
  /**
   * 读取对象已配置的租户授权，不扩大租户目录读取权限。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  List<Map<String,Object>> grants(Context c,String type);
  /**
   * 原子更新对象租户维护资格及审计，不删除历史发布和实例。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param tenant 经平台权限校验的目标租户 UUID
   * @param enabled 是否允许新操作；不能替代授权及业务状态判断
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void grant(Context c,String type,String tenant,boolean enabled);
  /**
   * 授权后读取草稿与发布版本，首次未保存返回 revision=-1。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  Map<String,Object> configuration(Context c,String type);
  /**
   * 读取当前操作兼容的已发布工作流版本，未装配引擎返回空集合。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param operationCode 对象内已登记操作编码
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  List<WorkflowDefinitionCatalog.Option> options(Context c,String type,String operationCode);
  /**
   * 按并发版本原子保存草稿及审计，不推进发布指针。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param revision 读取的并发版本；草稿或入口覆盖首次为 -1，已有记录回传原值
   * @param list 完整目标集合；绑定最多 50 条、每条条件最多 10 项，入口关系最多 100 项
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void save(Context c,String type,long revision,List<Binding> list);
  /**
   * 锁定草稿后原子发布不可变版本并追加审计，不改变运行中实例快照。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param revision 读取的并发版本；草稿或入口覆盖首次为 -1，已有记录回传原值
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  void publish(Context c,String type,long revision);
  /**
   * 在事务内固定发布快照并幂等解析唯一匹配策略，每次执行重新检查准入。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param operationCode 对象内已登记操作编码
   * @param object 业务服务授权读取的目标对象 UUID
   * @param basis 对象并发版本，非负，必须与已保存解析一致
   * @param facts 业务服务授权后重读的声明字段事实；每值最多 200 字，不接受任意客户端事实
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  Resolution resolveOperation(Context c,String type,String operationCode,String object,long basis,Map<String,String> facts);
  /**
   * 只读检查配置及目标能力可用性，不写解析或幂等回执，不保证后续执行成功。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param type 唯一代码声明的业务对象编码
   * @param code 对象内已登记操作编码
   * @param facts 业务服务授权后重读的声明字段事实；每值最多 200 字，不接受任意客户端事实
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  String configurationStatus(Context c,String type,String code,Map<String,String> facts);
  /**
   * 按可信租户及账号核验已解析结果，拒绝对象、版本和事实不一致。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param id 已解析结果 UUID，读取必须同时限定当前租户与账号
   * @param type 唯一代码声明的业务对象编码
   * @param object 业务服务授权读取的目标对象 UUID
   * @param basis 对象并发版本，非负，必须与已保存解析一致
   * @param facts 业务服务授权后重读的声明字段事实；每值最多 200 字，不接受任意客户端事实
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  Resolution verify(Context c,String id,String type,String object,long basis,Map<String,String> facts);
  /**
   * 复核已解析审批的目的、入口、对象和版本，拒绝非审批服务结果。
   * @param c 服务端建立的可信租户、账号及请求上下文，不接受正文覆盖
   * @param id 已解析结果 UUID，读取必须同时限定当前租户与账号
   * @param type 唯一代码声明的业务对象编码
   * @param object 业务服务授权读取的目标对象 UUID
   * @param basis 对象并发版本，非负，必须与已保存解析一致
   * @param snapshot 工作流通过授权业务端口重读并校验的审批快照，含用于绑定匹配的对象事实
   * @param purpose 声明的审批目的编码，不能由其他操作推断
   * @param entry 声明的审批入口，须与目的及当前操作一致
   * @return 授权范围内的业务结果；空集合与诊断阻断保持原接口语义，不伪造成功
   * @throws Rejection 主体、权限、版本、对象归属或业务条件不满足时拒绝
   */
  Resolution verifyApproval(Context c,String id,String type,String object,long basis,Map<String,String> snapshot,String purpose,String entry);

  /** 租户扩展定义和开关；首次 revision 为 -1，后续为当前修订号。 */
  record Extension(String fieldKey,String fieldType,String label,long revision,Map<String,String> mapping){}
  /** 同一对象的原子发布命令。缺省分区保持原状，触发器不可重复，各自携带乐观版本。 */
  record Release(long revision,List<Binding> bindings,CreationRule creation,List<OperationPlan> operations,Extension link){}
  /** 在一个事务内校验并发布全部分区，任一失败撤销整个批次。 */
  void release(Context c,String type,Release input);
  /** 原单独立补充属性，不修改冻结单据和审批输入。 */
  record Attribute(String fieldKey,String value,long revision,Long linkRevision,LinkInput arrival){
    /** 普通属性写入不附带协作命令。 */
    public Attribute(String fieldKey,String value,long revision){this(fieldKey,value,revision,null,null);}
    @Override public String toString(){return "Attribute[redacted]";}
  }
  /** 读取授权租户的设计与最近运行摘要。 */
  Map<String,Object> studio(Context c,String type);
  /** 新增字段或调整明确开放的关联。 */
  void configureStudio(Context c,String type,Extension input);
  /** 按真实来源记录授权返回补充属性与可用参数。 */
  Map<String,Object> recordOptions(Context c,String type,UUID record,boolean supplementalOnly);
  /** 校验字段定义及修订号后保存补充属性。 */
  UUID saveAttribute(Context c,String type,UUID record,Attribute input,boolean supplementalOnly);
  /** 按指定配置修订号执行已开放的业务操作，返回目标记录键。 */
  UUID runLink(Context c,String type,UUID record,long revision,LinkInput input);

  /** 映射键为目标字段，值为来源字段；修订号 -1 表示首次发布，规则替换不改历史。 */
  record CreationRule(long revision,boolean enabled,String target,int sourceVersion,int targetVersion,
                      Map<String,String> mapping,String codeSuffix,String nameSuffix){}
  /** @return 本租户可用的来源、目标、已保存配置和版本 */
  Map<String,Object> creationPlan(Context c,String type);
  /** 校验双方契约并按乐观版本发布；停用时保留上一个映射。 */
  void publishCreation(Context c,String type,CreationRule rule);

  /** 条件及目标。slot 为跨事件关联键，不能用于选择任意历史业务记录。 */
  record Branch(String slot,String field,String operator,String expected,String target,String action,
                int targetVersion,Map<String,String> mapping,String codeSuffix,String nameSuffix,
                Integer stage,Boolean compensate){
    /** V5 快照缺省为第一级且不补偿。 */
    public Branch{if(stage==null)stage=1;if(compensate==null)compensate=false;}
  }
  /** 每个来源操作独立维护修订号，首次 -1，发布后从 0 开始。 */
  record OperationPlan(String trigger,long revision,boolean enabled,int sourceVersion,List<Branch> branches){}
  /** 读取本租户允许的编排契约、当前方案及分支结果。 */
  Map<String,Object> operationPlans(Context c,String type);
  /** 验证并追加操作规则版本，停用只影响未执行的任务及以后事件。 */
  void publishOperations(Context c,String type,OperationPlan plan);
  /** 仅限真实 Outbox 消费事务调用，不开放浏览器事件入口。 */
  void deliverOperation(UUID tenant,UUID job,UUID event);

  /** 可靠事件在最终失败事务中通知，普通重试不得提前触发补偿。 */
  void abandonOperation(UUID tenant,UUID job,UUID event);
  /** 按可信租户和可管理对象读取同一链路的脱敏执行视图。 */
  List<Map<String,Object>> traceOperations(Context c,String type,UUID trace);
}
