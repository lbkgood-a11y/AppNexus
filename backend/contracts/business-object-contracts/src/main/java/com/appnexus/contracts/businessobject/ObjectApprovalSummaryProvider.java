package com.appnexus.contracts.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import java.util.Map;
import java.util.Set;

/**
 * 业务对象审批摘要与原单跳转的可选扩展 SPI。
 * <p>仅需要向审批工作台提供原单跳转入口或业务摘要投影的对象实现此接口，
 * 避免普通主数据对象在核心 {@link BusinessObjects.Provider} 上背负无关的审批方法。
 */
public interface ObjectApprovalSummaryProvider extends BusinessObjects.Provider {
  /**
   * 审批工作台可复用的已登记只读详情操作标识。
   * <p>该操作接收实例绑定的对象主键，仍由详情接口执行自身的统一授权。
   *
   * @return 已登记的只读详情操作标识；为 null 时沿用节点能力原入口
   */
  String approvalDocumentOperation();

  /**
   * 原单读取授权通过后允许在审批摘要中展示的业务字段键集合。
   *
   * @return 许可的摘要字段键集合；空集合表示仅展示工作流元数据
   */
  Set<String> approvalSummaryFields();

  /**
   * 摘要字段中由服务端生成 Markdown 片段的字段子集；默认没有。
   *
   * @return Markdown 摘要字段键集合，必须是 {@link #approvalSummaryFields()} 的子集
   */
  default Set<String> approvalSummaryMarkdownFields() {
    return Set.of();
  }

  /**
   * 按已登记原单读取操作投影审批摘要事实，拒绝访问其他记录版本。
   *
   * @param context  已完成工作流准入的可信账号及租户，仍需执行完整原单读取授权
   * @param recordId 当前实例绑定的记录 UUID
   * @param version  实例提交时的业务版本
   * @param fields   本声明许可的占位符子集，禁止返回未请求字段
   * @return 已授权的展示文本映射；无可用字段时返回空映射
   */
  Map<String, String> readApprovalSummary(Context context, String recordId, long version, Set<String> fields);
}
