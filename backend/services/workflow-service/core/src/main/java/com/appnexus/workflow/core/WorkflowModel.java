package com.appnexus.workflow.core;

import java.util.*;

/** 工作流受控定义；公开数据只表达配置，不执行任意表达式或业务代码。 */
public record WorkflowModel(
    String name,
    String objectType,
    String purpose,
    Mode mode,
    String entryCapability,
    List<Match> matches,
    List<Node> nodes,
    List<Edge> edges,
    Map<String, String> terminalActions,
    List<Person> copies,
    String withdrawalCapability,
    ApprovalSummary approvalSummary) {
  /** 兼容原内部构造方式；未配置摘要时保留原工作台展示。 */
  public WorkflowModel(String name, String objectType, String purpose, Mode mode,
      String entryCapability, List<Match> matches, List<Node> nodes, List<Edge> edges,
      Map<String, String> terminalActions, List<Person> copies, String withdrawalCapability) {
    this(name, objectType, purpose, mode, entryCapability, matches, nodes, edges,
        terminalActions, copies, withdrawalCapability, null);
  }

  /**
   * 审批实例显示配置，随已发布版本冻结，空白时沿用工作台默认显示。
   * @param title 纯文本标题，最多 100 个 UTF-16 代码单元
   * @param description 摘要描述，最多 500 个 UTF-16 代码单元
   * @param markdown 是否按 Markdown 展示描述，缺省为 false
   */
  public record ApprovalSummary(String title, String description, boolean markdown) {
    /** 旧版本及未指定格式的模板使用普通文本。 */
    public ApprovalSummary(String title, String description) {
      this(title, description, false);
    }
  }
  /** 兼容内部构造的无抄送/撤回模型；外部JSON缺省字段同样按未启用处理。 */
  public WorkflowModel(
      String name,
      String objectType,
      String purpose,
      Mode mode,
      String entryCapability,
      List<Match> matches,
      List<Node> nodes,
      List<Edge> edges,
      Map<String, String> terminalActions) {
    this(
        name,
        objectType,
        purpose,
        mode,
        entryCapability,
        matches,
        nodes,
        edges,
        terminalActions,
        List.of(),
        null);
  }

  /** APPROVAL 结束后投递结果；BUSINESS 在业务节点完成后结束。 */
  public enum Mode {
    APPROVAL,
    BUSINESS
  }

  /** 首批节点；复杂子流程由后续契约扩展，不接受任意 BPMN 导入。 */
  public enum Kind {
    START,
    END,
    REVIEW,
    HANDLE,
    ACTION,
    WAIT,
    CHOICE,
    MERGE,
    FORK,
    JOIN
  }

  /** 多人完成策略；办理节点与审核节点复用执行机制。 */
  public enum Completion {
    ALL,
    ANY,
    SEQUENTIAL
  }

  /** 选人规则；reference 使用稳定标识，allowSelf 默认 false。 */
  public record Person(String kind, String reference) {}

  /** 等值匹配条件，值来自业务快照；空集合表示适用所有组织/字段。 */
  public record Match(String field, String value) {}

  /** 画布坐标，单位像素，0—20000；仅展示，不参与选人、条件或引擎执行。 */
  public record Position(double x, double y) {
    /**
     * @throws IllegalArgumentException 坐标非有限数或超出0—20000像素时拒绝，草稿保存也不能绕过。
     */
    public Position {
      if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || y < 0 || x > 20000 || y > 20000)
        throw new IllegalArgumentException("NODE_POSITION_INVALID");
    }
  }

  /**
   * 节点声明。
   *
   * @param position 画布展示坐标，缺省自动排布；不参与执行语义
   * @param retries 自动动作最大重试次数，0—5 次，不含首次执行
   * @param timeoutSeconds 等待结果或任务期限，60—2592000 秒，超时只转异常不自动通过
   * @param capability 受控能力标识；HANDLE/ACTION/WAIT 必填
   * @param join 对应汇合节点标识，仅 FORK 必填
   * @param separate HANDLE 为 true 表示每人分别办理，false 表示共享内容仍由业务端并发校验
   */
  public record Node(
      String id,
      String name,
      Kind kind,
      List<Person> people,
      Completion completion,
      boolean allowSelf,
      String capability,
      Set<String> required,
      Map<String, String> input,
      int retries,
      int timeoutSeconds,
      String join,
      boolean separate,
      Position position) {
    /** 旧模型缺省自动排布，保留既有构造调用约定。 */
    public Node(
        String id,
        String name,
        Kind kind,
        List<Person> people,
        Completion completion,
        boolean allowSelf,
        String capability,
        Set<String> required,
        Map<String, String> input,
        int retries,
        int timeoutSeconds,
        String join,
        boolean separate) {
      this(
          id,
          name,
          kind,
          people,
          completion,
          allowSelf,
          capability,
          required,
          input,
          retries,
          timeoutSeconds,
          join,
          separate,
          null);
    }
  }

  /**
   * 条件连接，默认分支只允许一条；字段来自白名单，不执行用户脚本。
   * @param operator EQ/NE 为文本比较，NUM_EQ/NUM_NE/GT/GE/LT/LE 为十进制比较；缺省 EQ 兼容历史定义
   */
  public record Edge(String from, String to, String field, String value, boolean defaultEdge, String operator) {
    /** 历史等值连接默认 EQ，保留原内部构造约定。 */
    public Edge(String from, String to, String field, String value, boolean defaultEdge) {
      this(from, to, field, value, defaultEdge, null);
    }
  }

  /** 返回指定节点，未知节点立即拒绝，避免配置错误静默跳过。 */
  public Node node(String id) {
    return nodes.stream()
        .filter(n -> n.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("UNKNOWN_NODE"));
  }
}
