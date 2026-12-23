package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.BusinessObjectPlatform;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule;
import com.appnexus.platform.businessobject.port.CatalogGovernancePort;
import com.appnexus.platform.businessobject.port.ConfigurationCodec;
import com.appnexus.platform.businessobject.port.ConfigurationTransaction;
import com.appnexus.platform.businessobject.port.OrchestrationPersistencePort;
import java.util.*;
import java.util.function.Supplier;

/**
 * 主档同步创建编排用例服务。
 * <p>负责有向无环拓扑兼容校验、同步创建映射规则发布及原事务内的下游主档同步创建；
 * 使用 {@link TargetAction} 枚举消除目标动作魔法字符串。
 */
final class CreationPlanService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final ExtensionStudioService studio;
  private final RecordLinkService links;
  private final CatalogGovernancePort governanceStore;
  private final OrchestrationPersistencePort store;
  private final ConfigurationTransaction transaction;
  private final ConfigurationCodec codec;
  private final BusinessObjectPlatform platform;

  CreationPlanService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      ExtensionStudioService studio, RecordLinkService links, CatalogGovernancePort governanceStore,
      OrchestrationPersistencePort store, ConfigurationTransaction transaction, ConfigurationCodec codec,
      BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.governance = governance;
    this.studio = studio;
    this.links = links;
    this.governanceStore = governanceStore;
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
  }

  /** 以有向层级限制循环，父级编码不能被任意其他对象或字符串替代。 */
  boolean compatible(String source, String target) {
    if (!catalog.creations.containsKey(source) || !catalog.creations.containsKey(target)) return false;
    var from = catalog.creations.get(source).schema();
    var to = catalog.creations.get(target).schema();
    return !from.outputs().isEmpty() && !to.inputs().isEmpty() && from.level() < to.level()
        && (to.parent().isEmpty() || source.equals(to.parent()));
  }

  /** 仅投影通用执行器实际支持且由目标端口和对象共同声明的操作。 */
  List<String> targetActions(String type) {
    var port = catalog.creations.get(type);
    if (port == null) return List.of();
    var declared = catalog.descriptor(type).operations().stream().map(Operation::operationCode)
        .collect(java.util.stream.Collectors.toSet());
    return port.targetOperations().stream()
        .filter(TargetAction::isSupported)
        .filter(declared::contains)
        .filter(code -> !TargetAction.UPDATE.code().equals(code) || !port.updateInputs().isEmpty())
        .sorted().toList();
  }

  /** 读取本对象的同步创建输出字段、兼容目标及历史发布快照。 */
  Map<String, Object> creationPlan(Context c, String type) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      studio.permitConfiguration(c, type, null, false);
      var source = catalog.creations.get(type);
      var targets = new ArrayList<Map<String, Object>>();
      for (var entry : catalog.creations.entrySet()) {
        String target = entry.getKey();
        if (compatible(type, target) && catalog.granted(c.tenantId(), target)
            && Boolean.TRUE.equals(governanceStore.typeEnabled(target))) {
          var d = catalog.descriptor(target);
          targets.add(Map.of("type", target, "version", d.version(), "nameZh", d.nameZh(), "nameEn", d.nameEn(),
              "schema", entry.getValue().schema()));
        }
      }
      var history = new ArrayList<Map<String, Object>>();
      for (var snapshot : OrchestrationPersistencePort.CreationSnapshot.listOf(store.creationHistory(c.tenantId(), type, false))) {
        var copy = new LinkedHashMap<>(snapshot.raw());
        copy.put("mapping", codec.facts(snapshot.mapping()));
        history.add(copy);
      }
      return Map.of("outputs", source == null ? Map.of() : source.schema().outputs(),
          "targets", targets, "history", history);
    });
  }

  /** 持久化映射不信任客户端字段、目标版本或前端校验结果。 */
  void validateCreation(String source, CreationRule rule) {
    if (rule.target() == null || !compatible(source, rule.target()) || rule.mapping() == null || rule.mapping().isEmpty()
        || rule.codeSuffix() == null || !rule.codeSuffix().matches("[a-zA-Z0-9._-]{0,16}")
        || rule.nameSuffix() == null || rule.nameSuffix().length() > 40
        || rule.nameSuffix().codePoints().anyMatch(Character::isISOControl))
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    if (rule.sourceVersion() != catalog.descriptor(source).version()
        || rule.targetVersion() != catalog.descriptor(rule.target()).version())
      fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    var outputs = catalog.creations.get(source).schema().outputs();
    var to = catalog.creations.get(rule.target()).schema();
    if (!rule.mapping().keySet().containsAll(to.required())) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    for (var entry : rule.mapping().entrySet()) {
      String key = entry.getValue();
      String input = to.inputs().get(entry.getKey());
      String output = key == null ? null : outputs.get(key);
      if (input == null || output == null || !(input.equals(output)
          || ("TEXT".equals(input) && "CODE".equals(output))
          || ("PARENT".equals(input) && "code".equals(key) && source.equals(to.parent()))))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    }
    if ("PARENT".equals(to.inputs().get("parentCode")) && rule.codeSuffix().isEmpty() && to.distinctCode())
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
  }

  private CreationRule toRule(OrchestrationPersistencePort.CreationSnapshot snapshot) {
    return new CreationRule(snapshot.revision(), snapshot.enabled(), snapshot.target(),
        snapshot.sourceVersion(), snapshot.targetVersion(), codec.facts(snapshot.mapping()),
        snapshot.codeSuffix(), snapshot.nameSuffix());
  }

  /** 发布或停用同步创建编排规则，采用不可变修订号防并发覆盖。 */
  void publishCreation(Context c, String type, CreationRule input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      studio.permitConfiguration(c, type, null, true);
      var history = OrchestrationPersistencePort.CreationSnapshot.listOf(store.creationHistory(c.tenantId(), type, true));
      var old = history.isEmpty() ? null : toRule(history.getFirst());
      if (input.revision() != (old == null ? -1 : old.revision())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      if (input.enabled()) {
        validateCreation(type, input);
        catalog.requireReference(c, input.target());
        catalog.enabled(type);
        catalog.enabled(input.target());
        governance.verifyPageOperation(c, type, TargetAction.CREATE.code(), type + "." + TargetAction.CREATE.code());
        governance.verifyPageOperation(c, input.target(), TargetAction.CREATE.code(),
            input.target() + "." + TargetAction.CREATE.code());
      } else if (old == null || !old.enabled()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      var body = input.enabled() ? input : old;
      var next = new CreationRule(input.revision() + 1, input.enabled(), body.target(), body.sourceVersion(),
          body.targetVersion(), body.mapping(), body.codeSuffix(), body.nameSuffix());
      if (store.insertCreation(c.tenantId(), type, c.actorId(), next, codec.encode(next.mapping())) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, next.enabled() ? "CREATION_PUBLISH" : "CREATION_STOP");
    });
  }

  /** 在来源创建事务内执行已发布的同步创建规则；下游异常随主事务整体回滚。 */
  void afterCreate(Context c, String type, String id, Supplier<Map<String, String>> facts) {
    if (!catalog.creations.containsKey(type) || catalog.creations.get(type).schema().outputs().isEmpty()) return;
    var snapshot = OrchestrationPersistencePort.CreationSnapshot.firstOf(store.liveCreation(c.tenantId(), type, () -> platform.active(c)));
    if (snapshot.isEmpty()) return;
    var plan = toRule(snapshot.get());
    if (!plan.enabled()) return;
    transaction.afterRollback(() -> store.appendCreationRun(c.tenantId(), type, id, plan.target() + ".create",
        c.actorId(), plan.revision(), "CREATE_ROLLBACK", () -> platform.active(c)));
    validateCreation(type, plan);
    links.requireOperation(c, type, TargetAction.CREATE.code());
    links.requireOperation(c, type, "list");
    links.requireOperation(c, plan.target(), TargetAction.CREATE.code());
    var original = facts.get();
    var values = new LinkedHashMap<String, String>();
    for (var binding : plan.mapping().entrySet()) {
      String field = binding.getKey(), value = original.get(binding.getValue());
      if (value == null) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
      if ("code".equals(field)) value += plan.codeSuffix();
      if ("name".equals(field)) value += plan.nameSuffix();
      values.put(field, value);
    }
    var target = catalog.creations.get(plan.target());
    store.appendCreationRun(c.tenantId(), type, id, plan.target() + ".create", c.actorId(), plan.revision(),
        "CREATE_SUCCESS", () -> platform.active(c));
    String created = target.create(c, Map.copyOf(values));
    if (created == null || created.isBlank()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
  }
}
