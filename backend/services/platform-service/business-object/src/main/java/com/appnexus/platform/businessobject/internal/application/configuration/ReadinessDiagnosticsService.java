package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.BusinessObjectCapabilities;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.domain.configuration.ConfigurationRules.checkFacts;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;

/**
 * 租户业务对象接入就绪检查与运行前配置状态诊断服务。
 * <p>纯只读诊断，不写入配置、解析或业务任务，也不暴露受保护业务原文。
 */
final class ReadinessDiagnosticsService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final TenantBindingService bindings;
  private final CatalogGovernancePort governanceStore;
  private final TenantBindingPort bindingStore;
  private final ConfigurationCodec codec;

  ReadinessDiagnosticsService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      TenantBindingService bindings, CatalogGovernancePort governanceStore, TenantBindingPort bindingStore,
      ConfigurationCodec codec) {
    this.catalog = catalog;
    this.governance = governance;
    this.bindings = bindings;
    this.governanceStore = governanceStore;
    this.bindingStore = bindingStore;
    this.codec = codec;
  }

  /** 检查实际发布依赖，不创建解析或业务任务，配置管理者不能借检查读取业务对象原文。 */
  List<Check> readiness(Context c, String type) {
    catalog.manage(c, type);
    var d = catalog.descriptor(type);
    var result = new ArrayList<Check>();
    boolean enabled = Boolean.TRUE.equals(governanceStore.typeEnabled(type));
    var owner = catalog.executionProviders.get(type);
    var commands = BusinessObjectCapabilities.commandOperations(owner);
    var entries = governance.relationships(type);
    // 专用 API 和类型化命令均不走绑定解析。只在存在通用用户操作时查询当前租户的发布快照。
    boolean needsBindings = d.operations().stream().anyMatch(a -> ObjectGovernanceRules.requiresBinding(a, commands));
    var publishedOpt = needsBindings
        ? TenantBindingPort.PublishedSnapshot.firstOf(bindingStore.publishedConfigurationState(c.tenantId(), type))
        : Optional.<TenantBindingPort.PublishedSnapshot>empty();
    boolean stale = publishedOpt.isPresent() && !Objects.equals(d.version(),
        bindingStore.descriptorVersion(c.tenantId(), type, publishedOpt.get().publishedVersion()));
    var liveBindings = publishedOpt.isEmpty() || stale ? List.<Binding>of()
        : bindings.connected(type, codec.bindings(publishedOpt.get().published()));
    for (var a : d.operations()) {
      String code = a.operationCode();
      result.add(new Check(code, "STATIC", "TYPE_ENABLED", enabled, type));
      // 必须使用未经过禁用过滤的原声明。主入口或别名任一可用即满足行为级检查。
      boolean declared = a.pageOperation() != null || !a.aliases().isEmpty();
      boolean connected = entries.stream().anyMatch(entry -> entry.operationCode().equals(code));
      result.add(new Check(code, "STATIC", "PAGE_RELATION", !declared ? CheckStatus.NOT_APPLICABLE
          : connected ? CheckStatus.PASSED : CheckStatus.FAILED, a.operationId()));
      if (commands.contains(code)) {
        var runtime = BusinessObjectCapabilities.commandRuntime(owner);
        if (runtime == null || runtime.inputTypes().get(code) == null)
          result.add(new Check(code, "STATIC", "COMMAND_UNAVAILABLE", false, a.operationId()));
      }
      if (!ObjectGovernanceRules.requiresBinding(a, commands)) {
        result.add(new Check(code, "STATIC", "PUBLISHED_BINDING", CheckStatus.NOT_APPLICABLE, type));
        continue;
      }
      var selected = liveBindings.stream().filter(b -> b.operationCode().equals(code)).toList();
      // 与运行解析保持版本和服务边界一致；静态诊断不模拟具体记录的条件命中。
      boolean incompatible = stale || selected.stream().anyMatch(b -> !a.supportedServices().contains(b.service()));
      var status = incompatible ? CheckStatus.FAILED : selected.isEmpty()
          ? CheckStatus.PENDING_CONFIGURATION : CheckStatus.PASSED;
      result.add(new Check(code, "STATIC", "PUBLISHED_BINDING", status, type));
      if (status != CheckStatus.PASSED) continue;
      for (var b : selected) {
        if (b.service().equals("WORKFLOW"))
          result.add(new Check(a.operationCode(), "STATIC", "WORKFLOW_VERSION",
              bindings.options(c, type, a.operationCode()).stream()
                  .anyMatch(o -> o.id().equals(b.definitionId()) && o.version() == b.definitionVersion()),
              b.definitionId() + ":" + b.definitionVersion()));
        if (b.service().equals("PRINT")) {
          result.add(new Check(a.operationCode(), "STATIC", "PRINT_SCENE",
              bindings.scenes(c, type, a.operationCode()).stream().anyMatch(s -> s.code().equals(b.sceneCode())),
              b.sceneCode()));
          var port = bindings.printingSupplier().get();
          if (port == null)
            result.add(new Check(code, "LIVE", "RENDERER_ONLINE", CheckStatus.UNCHECKED, b.sceneCode()));
          else
            result.add(new Check(a.operationCode(), "LIVE", "RENDERER_ONLINE",
                port.rendererOnline(
                    new com.appnexus.contracts.printing.PrintContext(c.tenantId(), c.actorId(), c.requestId())),
                b.sceneCode()));
        }
      }
    }
    return List.copyOf(result);
  }

  /** 只读预检复用同一绑定过滤规则，不写入业务对象解析及幂等记录。 */
  String configurationStatus(Context c, String type, String code, Map<String, String> facts) {
    catalog.requireActive(c);
    catalog.action(type, code);
    checkFacts(catalog.descriptor(type), facts);
    if (!Boolean.TRUE.equals(governanceStore.typeEnabled(type))) return "TYPE_DISABLED";
    if (!catalog.granted(c.tenantId(), type)) return "TENANT_NOT_GRANTED";
    var publishedOpt = TenantBindingPort.PublishedSnapshot.firstOf(bindingStore.publishedConfigurationState(c.tenantId(), type));
    if (publishedOpt.isEmpty()) return "CONFIGURATION_NOT_PUBLISHED";
    var published = publishedOpt.get();
    var version = bindingStore.descriptorVersion(c.tenantId(), type, published.publishedVersion());
    if (version == null || version != catalog.descriptor(type).version()) return "CONTRACT_CHANGED";
    var matches = bindings.matchingBindings(type, code, published.published(), facts);
    if (matches.size() != 1)
      return matches.isEmpty() ? "CONFIGURATION_NOT_MATCHED" : "CONFIGURATION_AMBIGUOUS";
    var binding = matches.getFirst();
    if (binding.service().equals("WORKFLOW")) {
      var port = bindings.workflowsSupplier().get();
      if (port == null) return "WORKFLOW_UNAVAILABLE";
      var contract = catalog.approval(catalog.descriptor(type), catalog.action(type, code));
      if (!port.available(catalog.wc(c), type, contract.purpose(), contract.entry(), contract.outcomes(),
          binding.definitionId(), binding.definitionVersion()))
        return "WORKFLOW_TARGET_INVALID";
    }
    if (binding.service().equals("PRINT")) {
      var port = bindings.printingSupplier().get();
      if (port == null) return "PRINT_UNAVAILABLE";
      var contract = catalog.action(type, code).printing();
      if (contract == null || !port.sceneAvailable(
          new com.appnexus.contracts.printing.PrintContext(c.tenantId(), c.actorId(), c.requestId()),
          contract.dataContract(), binding.sceneCode()))
        return "PRINT_TARGET_INVALID";
    }
    return "READY";
  }
}
