package com.appnexus.contracts.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.CreationPort;
import com.appnexus.contracts.businessobject.BusinessObjects.Descriptor;
import com.appnexus.contracts.businessobject.BusinessObjects.Operation;
import com.appnexus.contracts.businessobject.BusinessObjects.PreparationLink;
import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import com.appnexus.contracts.businessobject.BusinessObjects.RecordLink;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 业务对象可选能力 SPI 的统一解析入口。
 * <p>优先识别独立扩展接口（{@link ObjectApprovalSummaryProvider}、{@link ObjectCommandProvider}、
 * {@link ObjectCreationProvider}、{@link ObjectRecordLinkProvider}），同时对存量覆写
 * {@link Provider} 默认桥接方法的实现保持向后兼容。
 */
public final class BusinessObjectCapabilities {
  private BusinessObjectCapabilities() {}

  /**
   * 解析对象的审批摘要扩展能力。
   *
   * @param provider 唯一业务对象提供者
   * @return 审批摘要提供者；未声明原单详情或摘要字段时返回空
   */
  public static Optional<ObjectApprovalSummaryProvider> approvalSummary(Provider provider) {
    Objects.requireNonNull(provider, "BUSINESS_OBJECT_PROVIDER_REQUIRED");
    if (provider instanceof ObjectApprovalSummaryProvider spi) return Optional.of(spi);
    String documentOperation = provider.approvalDocumentOperation();
    Set<String> summaryFields = provider.approvalSummaryFields();
    if (documentOperation == null && (summaryFields == null || summaryFields.isEmpty())) {
      return Optional.empty();
    }
    return Optional.of(new LegacyApprovalSummaryAdapter(provider));
  }

  /**
   * 解析对象的审批原单只读详情操作标识。
   *
   * @param provider 唯一业务对象提供者
   * @return 原单详情操作标识，未声明返回 null
   */
  public static String approvalDocumentOperation(Provider provider) {
    return approvalSummary(provider).map(ObjectApprovalSummaryProvider::approvalDocumentOperation).orElse(null);
  }

  /**
   * 解析对象的审批摘要许可字段集合。
   *
   * @param provider 唯一业务对象提供者
   * @return 许可摘要字段集合，未声明返回空集合
   */
  public static Set<String> approvalSummaryFields(Provider provider) {
    return approvalSummary(provider).map(ObjectApprovalSummaryProvider::approvalSummaryFields).orElse(Set.of());
  }

  /**
   * 解析对象的类型化命令扩展能力。
   *
   * @param provider 唯一业务对象提供者
   * @return 类型化命令提供者；未声明命令操作且无运行时返回空
   */
  public static Optional<ObjectCommandProvider> commands(Provider provider) {
    Objects.requireNonNull(provider, "BUSINESS_OBJECT_PROVIDER_REQUIRED");
    if (provider instanceof ObjectCommandProvider spi) return Optional.of(spi);
    Set<String> ops = provider.commandOperations();
    BusinessObjectCommandRuntime runtime = provider.commandRuntime();
    if ((ops == null || ops.isEmpty()) && runtime == null) return Optional.empty();
    return Optional.of(new LegacyCommandAdapter(provider));
  }

  /**
   * 读取对象声明的类型化命令操作编码集合。
   *
   * @param provider 唯一业务对象提供者
   * @return 命令操作编码集合，未声明返回空集合
   */
  public static Set<String> commandOperations(Provider provider) {
    return commands(provider).map(ObjectCommandProvider::commandOperations).orElse(Set.of());
  }

  /**
   * 读取对象声明的命令运行时。
   *
   * @param provider 唯一业务对象提供者
   * @return 命令运行时，未装配返回 null
   */
  public static BusinessObjectCommandRuntime commandRuntime(Provider provider) {
    return commands(provider).map(ObjectCommandProvider::commandRuntime).orElse(null);
  }

  /**
   * 读取对象指定命令操作的许可权限集合。
   *
   * @param provider  唯一业务对象提供者
   * @param operation 目标命令操作声明
   * @return 许可权限集合
   */
  public static Set<String> commandPermissions(Provider provider, Operation operation) {
    return commands(provider)
        .map(spi -> spi.commandPermissions(operation))
        .orElseGet(() -> Set.of(operation.permissionCode()));
  }

  /**
   * 解析对象的受控创建与并行操作编排端口。
   *
   * @param provider 唯一业务对象提供者
   * @return 创建端口，未开放返回空
   */
  public static Optional<CreationPort> creationPort(Provider provider) {
    Objects.requireNonNull(provider, "BUSINESS_OBJECT_PROVIDER_REQUIRED");
    CreationPort port = provider instanceof ObjectCreationProvider spi ? spi.creationPort() : provider.creationPort();
    return Optional.ofNullable(port);
  }

  /**
   * 解析对象的跨对象协作链接端口。
   *
   * @param provider 唯一业务对象提供者
   * @return 协作链接端口，未开放返回空
   */
  public static Optional<RecordLink> recordLink(Provider provider) {
    Objects.requireNonNull(provider, "BUSINESS_OBJECT_PROVIDER_REQUIRED");
    RecordLink link = provider instanceof ObjectRecordLinkProvider spi ? spi.recordLink() : provider.recordLink();
    return Optional.ofNullable(link);
  }

  /**
   * 解析对象的异步预备事件执行端口。
   *
   * @param provider 唯一业务对象提供者
   * @return 预备事件端口，仅当真实协作链接实现 {@link PreparationLink} 时返回
   */
  public static Optional<PreparationLink> preparationLink(Provider provider) {
    return recordLink(provider)
        .filter(PreparationLink.class::isInstance)
        .map(PreparationLink.class::cast);
  }

  private record LegacyApprovalSummaryAdapter(Provider delegate) implements ObjectApprovalSummaryProvider {
    @Override public Descriptor descriptor() { return delegate.descriptor(); }
    @Override public String approvalDocumentOperation() { return delegate.approvalDocumentOperation(); }
    @Override public Set<String> approvalSummaryFields() { return delegate.approvalSummaryFields(); }
    @Override public Set<String> approvalSummaryMarkdownFields() { return delegate.approvalSummaryMarkdownFields(); }
    @Override public Map<String, String> readApprovalSummary(Context context, String recordId, long version, Set<String> fields) {
      return delegate.readApprovalSummary(context, recordId, version, fields);
    }
  }

  private record LegacyCommandAdapter(Provider delegate) implements ObjectCommandProvider {
    @Override public Descriptor descriptor() { return delegate.descriptor(); }
    @Override public Set<String> commandOperations() { return delegate.commandOperations(); }
    @Override public Set<String> commandPermissions(Operation operation) { return delegate.commandPermissions(operation); }
    @Override public BusinessObjectCommandRuntime commandRuntime() { return delegate.commandRuntime(); }
  }
}
