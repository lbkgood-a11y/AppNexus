package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import static com.appnexus.platform.businessobject.internal.domain.configuration.ConfigurationRules.*;
import com.appnexus.contracts.workflow.WorkflowDefinitionCatalog;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * 租户业务对象策略绑定、草稿发布与运行解析用例服务。
 * <p>集中管理租户绑定草稿、不可变版本发布、工作流/打印候选目录查询及幂等绑定解析。
 */
final class TenantBindingService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final ConfigurationStore store;
  private final ConfigurationTransaction transaction;
  private final ConfigurationCodec codec;
  private final BusinessObjectPlatform platform;
  private final Supplier<WorkflowDefinitionCatalog> workflows;
  private Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing = () -> null;

  TenantBindingService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      ConfigurationStore store, ConfigurationTransaction transaction, ConfigurationCodec codec,
      BusinessObjectPlatform platform, Supplier<WorkflowDefinitionCatalog> workflows) {
    this.catalog = catalog;
    this.governance = governance;
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
    this.workflows = workflows;
  }

  /** 延迟装配公开打印目录，关闭打印不应影响纯直接行为。 */
  void printing(Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing) {
    this.printing = printing;
  }

  Supplier<com.appnexus.contracts.printing.BusinessPrinting> printingSupplier() {
    return printing;
  }

  Supplier<WorkflowDefinitionCatalog> workflowsSupplier() {
    return workflows;
  }

  /** 返回行为投影契约兼容场景，配置管理授权与打印数据读取权分离。 */
  List<com.appnexus.contracts.printing.BusinessPrinting.Scene> scenes(Context c, String type, String code) {
    catalog.manage(c, type);
    var a = catalog.action(type, code);
    if (a.printing() == null) return List.of();
    var port = printing.get();
    if (port == null) return List.of();
    return port.scenes(new com.appnexus.contracts.printing.PrintContext(c.tenantId(), c.actorId(), c.requestId()),
        a.printing().dataContract());
  }

  /** 按行为读取兼容审批目录；仅 BUSINESS 行为不要求工作流可用。 */
  List<WorkflowDefinitionCatalog.Option> options(Context c, String type, String operationCode) {
    catalog.manage(c, type);
    var d = catalog.descriptor(type);
    var action = catalog.action(type, operationCode);
    if (!action.supportedServices().contains("WORKFLOW")) return List.of();
    var contract = catalog.approval(d, action);
    var port = workflows.get();
    if (port == null) return List.of();
    return port.published(catalog.wc(c), type, contract.purpose(), contract.entry(), contract.outcomes());
  }

  /** 复用租户配置读取和发布快照查询，供关联页面区分编辑与生效状态。 */
  Map<String, Object> configuration(Context c, String type) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      // 草稿与不可变历史共用同一事务、租户和对象键的只读许可。
      store.authorizeStudio(c.tenantId(), type, null, false,
          () -> platform.tenantAdministrator(c) && catalog.granted(c.tenantId(), type));
      var rows = store.configuration(c.tenantId(), type);
      if (rows.isEmpty())
        return Map.of("revision", -1, "publishedVersion", 0, "bindings", List.of(),
            "publishedBindings", List.of(), "publishedHistory", List.of());
      var draft = rows.getFirst();
      int version = ((Number) draft.get("published_version")).intValue();
      var result = new LinkedHashMap<String, Object>();
      if (draft.containsKey("audit")) result.put("audit", draft.get("audit"));
      result.put("revision", draft.get("revision"));
      result.put("publishedVersion", version);
      result.put("bindings", connected(type, codec.bindings(draft.get("draft"))));
      if (version == 0) {
        result.put("publishedBindings", List.of());
      } else {
        var released = store.publishedConfigurationState(c.tenantId(), type);
        // 版本不一致时省略快照，避免将并发发布后的绑定标记为旧版本生效。
        if (!released.isEmpty() && ((Number) released.getFirst().get("published_version")).intValue() == version)
          result.put("publishedBindings", connected(type, codec.bindings(released.getFirst().get("published"))));
      }
      result.put("publishedHistory", publishedHistory(c, type));
      return result;
    });
  }

  /** 读取最近不可变发布快照；历史版本若与当前对象契约不兼容仅标注不兼容，不抛异常阻塞配置页打开。 */
  private List<Map<String, Object>> publishedHistory(Context c, String type) {
    int currentContract = catalog.descriptor(type).version();
    var history = new ArrayList<Map<String, Object>>();
    for (var row : store.configurationVersions(c.tenantId(), type)) {
      int snapshotVersion = ((Number) row.get("version")).intValue();
      int contractVersion = ((Number) row.get("descriptorVersion")).intValue();
      boolean compatible = contractVersion == currentContract;
      List<Binding> snapshotBindings = List.of();
      if (compatible) {
        try {
          snapshotBindings = connected(type, codec.bindings(row.get("bindings")));
        } catch (RuntimeException incompatible) {
          compatible = false;
        }
      }
      var item = new LinkedHashMap<String, Object>();
      item.put("version", snapshotVersion);
      item.put("descriptorVersion", contractVersion);
      item.put("compatible", compatible);
      var audit = row.get("audit") instanceof Map<?, ?> block ? block : Map.of();
      item.put("audit", audit);
      item.put("createdAt", Objects.toString(audit.get("createdAt"), Objects.toString(row.get("createdAt"), "")));
      item.put("bindings", snapshotBindings);
      history.add(Map.copyOf(item));
    }
    return List.copyOf(history);
  }

  /** 保存只更新草稿；revision=-1 仅首次，绑定上限 50、每条条件最多 10 项，防止无界配置。 */
  void save(Context c, String type, long revision, List<Binding> list) {
    transaction.run(() -> {
      catalog.manage(c, type);
      var normalized = connected(type, list);
      validate(c, type, normalized);
      if (revision == -1) {
        if (store.createDraft(c.tenantId(), type, codec.encode(normalized)) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (store.updateDraft(codec.encode(normalized), c.tenantId(), type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, "DRAFT_SAVED");
    });
  }

  /** 原子发布并保留历史；运行中实例不读取最新映射。 */
  void publish(Context c, String type, long revision) {
    transaction.run(() -> {
      catalog.manage(c, type);
      var rows = store.lockConfiguration(c.tenantId(), type);
      if (rows.isEmpty() || ((Number) rows.getFirst().get("revision")).longValue() != revision)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      var r = rows.getFirst();
      var list = connected(type, codec.bindings(r.get("draft")));
      // 只校验锁定的候选草稿，旧发布版缺失或已过期不能阻止首次发布和修复。
      catalog.enabled(type);
      validate(c, type, list);
      if (list.stream().anyMatch(binding -> "PRINT".equals(binding.service()))) {
        var port = printing.get();
        if (port == null || !port.rendererOnline(new com.appnexus.contracts.printing.PrintContext(
            c.tenantId(), c.actorId(), c.requestId()))) fail(503, "PRINT_UNAVAILABLE");
      }
      int version = ((Number) r.get("published_version")).intValue() + 1;
      String encoded = codec.encode(list);
      store.appendConfigurationVersion(c.tenantId(), type, version, catalog.descriptor(type).version(), encoded,
          c.actorId());
      store.publishConfiguration(encoded, encoded, version, c.tenantId(), type);
      catalog.audit(c, type, "PUBLISHED");
    });
  }

  /** 每种已登记业务行为独立选择策略；共享权限码不能代替行为隔离。 */
  Resolution resolveOperation(Context c, String type, String operationCode, String object, long basis,
      Map<String, String> facts) {
    catalog.action(type, operationCode);
    UUID.fromString(c.requestId());
    UUID.fromString(object);
    if (basis < 0) fail(400, "BUSINESS_OBJECT_BASIS_INVALID");
    catalog.requireActive(c);
    checkFacts(catalog.descriptor(type), facts);
    return transaction.call(() -> {
      // 已解析请求也不能绕过紧急停用；完成业务的重放由业务对象状态直接返回。
      catalog.enabled(type);
      // 配置行共享锁固定发布版本；唯一键处理不同进程同请求的并发，冲突后重读原结果。
      var prior = store.resolutionByRequest(c.tenantId(), c.actorId(), c.requestId());
      if (!prior.isEmpty()) {
        var saved = check(c, prior.getFirst(), type, object, basis, facts);
        if (!saved.operationCode().equals(operationCode))
          fail(409, "BUSINESS_OBJECT_IDEMPOTENCY_CONFLICT");
        return saved;
      }
      var rows = store.sharePublishedConfiguration(c.tenantId(), type);
      if (rows.isEmpty()) fail(409, "BUSINESS_OBJECT_FLOW_NOT_BOUND");
      var r = rows.getFirst();
      Integer descriptorVersion = store.descriptorVersion(c.tenantId(), type, r.get("published_version"));
      if (descriptorVersion == null || descriptorVersion != catalog.descriptor(type).version())
        fail(409, "BUSINESS_OBJECT_CONTRACT_CHANGED");
      var matches = matchingBindings(type, operationCode, r.get("published"), facts);
      if (matches.size() != 1)
        fail(409, matches.isEmpty() ? "BUSINESS_OBJECT_FLOW_NOT_MATCHED" : "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT");
      var b = matches.getFirst();
      store.createResolution(UUID.randomUUID().toString(), c.tenantId(), c.actorId(), c.requestId(), type, object,
          basis, r.get("published_version"), b.definitionId(),
          b.service().equals("WORKFLOW") ? b.definitionVersion() : null, codec.encode(new TreeMap<>(facts)),
          b.operationCode(), b.service(), b.sceneCode(),
          b.service().equals("PRINT") ? catalog.action(type, operationCode).printing().dataContract() : null);
      return check(c, store.requiredResolutionByRequest(c.tenantId(), c.actorId(), c.requestId()), type, object, basis,
          facts);
    });
  }

  /**
   * 正式解析与只读预检共享唯一匹配规则，防止权限/状态允许但配置判定漂移。
   */
  List<Binding> matchingBindings(String type, String code, Object published, Map<String, String> facts) {
    var operation = catalog.action(type, code);
    return connected(type, codec.bindings(published)).stream()
        .filter(binding -> binding.operationCode().equals(code)
            && operation.supportedServices().contains(binding.service()))
        .filter(binding -> binding.conditions().stream()
            .allMatch(condition -> test(catalog.descriptor(type), condition, facts)))
        .toList();
  }

  Resolution verify(Context c, String id, String type, String object, long basis, Map<String, String> facts) {
    catalog.requireActive(c);
    catalog.enabled(type);
    var rows = store.resolutionById(c.tenantId(), c.actorId(), id);
    if (rows.isEmpty()) fail(403, "BUSINESS_OBJECT_RESOLUTION_DENIED");
    var result = check(c, rows.getFirst(), type, object, basis, facts);
    if (!result.service().equals("WORKFLOW")) fail(409, "BUSINESS_OBJECT_APPROVAL_REQUIRED");
    return result;
  }

  /**
   * 校验工作流启动前的公共操作解析结果。工作流快照包含审批能力契约声明的全部字段，
   * 此处仅按对象声明的条件事实字段投影后与解析记录逐项比对，确保绑定条件未被篡改，
   * 同时允许审批能力契约携带比条件字段更丰富的只读展示字段。
   */
  Resolution verifyApproval(Context c, String id, String type, String object, long basis,
      Map<String, String> facts, String purpose, String entry) {
    var descriptor = catalog.descriptor(type);
    Map<String, String> basisFacts = new LinkedHashMap<>();
    for (var field : descriptor.fields()) {
      if (facts != null && facts.containsKey(field.key())) {
        basisFacts.put(field.key(), facts.get(field.key()));
      }
    }
    var result = verify(c, id, type, object, basis, basisFacts);
    var contract = catalog.approval(descriptor, catalog.action(type, result.operationCode()));
    if (!contract.purpose().equals(purpose) || !contract.entry().equals(entry))
      fail(409, "BUSINESS_OBJECT_APPROVAL_CONTRACT_REQUIRED");
    return result;
  }

  private Resolution check(Context c, Map<String, Object> r, String type, String object, long basis,
      Map<String, String> facts) {
    Map<String, String> saved = codec.facts(r.get("facts"));
    if (!type.equals(r.get("object_type")) || !object.equals(r.get("object_id"))
        || basis != ((Number) r.get("basis_version")).longValue() || !saved.equals(facts))
      fail(409, "BUSINESS_OBJECT_IDEMPOTENCY_CONFLICT");
    return new Resolution(r.get("id").toString(), c.tenantId(), type, object, basis,
        ((Number) r.get("configuration_version")).intValue(), Objects.toString(r.get("definition_id"), null),
        r.get("definition_version") == null ? 0 : ((Number) r.get("definition_version")).intValue(), saved,
        r.get("operation_code").toString(), r.get("service").toString(), Objects.toString(r.get("scene_code"), null),
        Objects.toString(r.get("data_contract"), null));
  }

  private void validate(Context c, String type, List<Binding> list) {
    if (list == null || list.isEmpty() || list.size() > 50)
      fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
    var optionCache = new HashMap<String, List<WorkflowDefinitionCatalog.Option>>();
    var relations = governance.relationships(type);
    var candidates = governance.pageCandidates(type);
    var ids = new HashSet<String>();
    var signatures = new HashSet<String>();
    for (var b : list) {
      UUID.fromString(b.id());
      if (!ids.add(b.id()) || b.name() == null || b.name().isBlank() || b.name().length() > 100
          || b.conditions() == null || b.conditions().size() > 10)
        fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
      var action = catalog.action(type, b.operationCode());
      // 策略属于行为，不属于按钮；至少一个入口可用即可维护，具体入口执行时独立复核。
      if (candidates.stream().anyMatch(p -> p.compatibleOperationCode().equals(b.operationCode()))
          && relations.stream().noneMatch(r -> r.operationCode().equals(b.operationCode())))
        fail(409, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
      if (action.interaction().trigger() != InteractionContract.Trigger.USER_ACTION)
        fail(400, "INTERACTION_TRIGGER_UNSUPPORTED");
      // 直达命令与专用操作不能借同一对象上的其他可配置能力获得绑定资格。
      if (!ObjectGovernanceRules.requiresBinding(action, catalog.executionProviders.get(type).commandOperations())
          || !action.supportedServices().contains(b.service()))
        fail(400, "BUSINESS_OBJECT_ACTION_INVALID");
      if (b.service().equals("PRINT")) {
        if (b.definitionId() != null || b.definitionVersion() != 0
            || scenes(c, type, b.operationCode()).stream().noneMatch(scene -> scene.code().equals(b.sceneCode())))
          fail(409, "BUSINESS_OBJECT_PRINT_SCENE_INVALID");
      } else if (b.service().equals("BUSINESS")) {
        if (b.definitionId() != null || b.definitionVersion() != 0)
          fail(400, "BUSINESS_OBJECT_DIRECT_FLOW_INVALID");
      } else if (optionCache.computeIfAbsent(b.operationCode(), key -> options(c, type, key)).stream()
          .noneMatch(o -> o.id().equals(b.definitionId()) && o.version() == b.definitionVersion()))
        fail(409, "BUSINESS_OBJECT_FLOW_INCOMPATIBLE");
      if (!b.service().equals("PRINT") && b.sceneCode() != null)
        fail(400, "BUSINESS_OBJECT_PRINT_SCENE_INVALID");
      if (!signatures.add(b.operationCode() + ":" + codec.encode(b.conditions())))
        fail(409, "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT");
      for (var condition : b.conditions()) {
        var field = catalog.descriptor(type).fields().stream().filter(f -> f.key().equals(condition.field()))
            .findFirst().orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_FIELD_INVALID"));
        if (condition.value() == null || condition.value().length() > 200
            || !Set.of("EQ", "NE", "GT", "GE", "LT", "LE").contains(condition.operator())
            || (!field.type().equals("NUMBER") && !Set.of("EQ", "NE").contains(condition.operator())))
          fail(400, "BUSINESS_OBJECT_CONDITION_INVALID");
        scalar(field, condition.value());
      }
    }
    for (var b : list)
      if (b.conditions().isEmpty()
          && list.stream().filter(other -> other.operationCode().equals(b.operationCode())).count() > 1)
        fail(409, "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT");
  }

  /** 核验显式操作属于当前行为；不补默认值、不接受跨类型或空选择。 */
  List<Binding> connected(String type, List<Binding> list) {
    if (list == null) fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
    return list.stream().map(b -> {
      var action = catalog.descriptor(type).operations().stream().filter(a -> a.operationCode().equals(b.operationCode()))
          .findFirst().orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_ACTION_INVALID"));
      String operation = Objects.requireNonNull(b.operationId(), "INTERACTION_OPERATION_REQUIRED");
      if (!action.operationId().equals(operation)
          && action.aliases().stream().noneMatch(a -> a.operationId().equals(operation)))
        fail(400, "BUSINESS_OBJECT_PAGE_OPERATION_INVALID");
      return new Binding(b.id(), b.name(), b.definitionId(), b.definitionVersion(), b.conditions(), b.operationCode(),
          b.service(), action.operationId(), b.sceneCode());
    }).toList();
  }
}
