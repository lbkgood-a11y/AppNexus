package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules.GovernanceTier;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;

/**
 * 平台业务对象目录与入口治理用例服务。
 * <p>负责平台与租户目录投影、交互契约目录、平台启停、租户可配置对象授权以及页面入口管控。
 */
final class CatalogGovernanceService {
  private final DeclaredObjectCatalog catalog;
  private final ConfigurationStore store;
  private final ConfigurationTransaction transaction;
  private final ConfigurationCodec codec;
  private final BusinessObjectPlatform platform;

  CatalogGovernanceService(DeclaredObjectCatalog catalog, ConfigurationStore store,
      ConfigurationTransaction transaction, ConfigurationCodec codec, BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
  }

  /** 从唯一业务声明生成交互目录；无消息执行器时不生成可绑定的消息能力。 */
  List<InteractionContract> contracts() {
    return catalog.types.values().stream().flatMap(d -> d.operations().stream()).map(Operation::interaction)
        .sorted(Comparator.comparing(InteractionContract::code)).toList();
  }

  /** 管理目录；平台返回全量对象与治理层级，租户仅返回已授权且具备可配置能力的业务对象。 */
  List<Map<String, Object>> catalog(Context c, boolean global) {
    if (global) catalog.requirePlatform(c);
    else catalog.requireManager(c);
    var visible = catalog.types.keySet().stream()
        .filter(type -> global || (catalog.tenantConfigurable(type) && catalog.granted(c.tenantId(), type)))
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
    return catalog.types.values().stream().sorted(Comparator.comparing(Descriptor::objectType))
        .filter(d -> visible.contains(d.objectType()))
        .map(d -> {
          var state = store.typeState(d.objectType());
          var objectTier = catalog.tier(d.objectType());
          var entry = new LinkedHashMap<String, Object>(Map.of(
              "descriptor", global ? d : effectiveDescriptor(d),
              "relations", visibleRelations(d.objectType(), visible),
              "enabled", !state.isEmpty() && Boolean.TRUE.equals(state.getFirst().get("enabled")),
              "revision", state.isEmpty() ? 0L : state.getFirst().get("revision"),
              "governanceTier", objectTier.name(),
              "tenantConfigurable", objectTier == GovernanceTier.CONFIGURABLE_BUSINESS_OBJECT));
          // 完整来源可能含内部表列，只有通过平台目录管理准入的请求获得它。
          if (global) catalog.executionProviders.get(d.objectType()).fieldModel()
              .ifPresent(model -> entry.put("fieldModel", model));
          return Map.copyOf(entry);
        }).toList();
  }

  /** 同一个投影生成正反向视图，两端均须可见，绝不以来源授权代替目标准入。 */
  private List<Map<String, Object>> visibleRelations(String type, Set<String> visible) {
    var result = new ArrayList<Map<String, Object>>();
    catalog.relations.forEach((source, items) -> {
      if (!visible.contains(source)) return;
      for (var relation : items) {
        String target = relation.target();
        if (!visible.contains(target) || (!type.equals(source) && !type.equals(target))) continue;
        result.add(Map.of(
            "source", source,
            "sourceVersion", catalog.types.get(source).version(),
            "target", target,
            "targetVersion", catalog.types.get(target).version(),
            "definition", relation,
            "authorizedOperation", catalog.action(target, relation.targetOperation()).operationId(),
            "writeOwner", relation.kind() == RelationKind.REFERENCE ? source : target,
            "direction", type.equals(source) ? "OUT" : "IN"));
      }
    });
    return List.copyOf(result);
  }

  /** 已接入操作与管控状态；revision=-1 为无覆盖记录，代码登记自动生效。 */
  Map<String, Object> pageRelationships(Context c, String type) {
    catalog.requirePlatform(c);
    catalog.descriptor(type);
    var rows = store.pageRelationshipState(type);
    return Map.of(
        "revision", rows.isEmpty() ? -1L : rows.getFirst().get("revision"),
        "relationships", relationships(type),
        "candidates", pageCandidates(type));
  }

  /** 仅允许关联同一对象及兼容行为的已登记页面操作，更新后立即约束所有租户执行。 */
  void savePageRelationships(Context c, String type, long revision, List<PageRelationship> list) {
    transaction.run(() -> {
      catalog.requirePlatform(c);
      catalog.descriptor(type);
      if (list == null || list.size() > 100) fail(400, "BUSINESS_OBJECT_PAGE_RELATION_INVALID");
      var candidates = new HashMap<String, PageCandidate>();
      for (var candidate : pageCandidates(type)) candidates.put(candidate.operationId(), candidate);
      var seen = new HashSet<String>();
      var normalized = new ArrayList<PageRelationship>();
      for (var item : list) {
        if (item == null || item.operationCode() == null || item.operationId() == null)
          fail(400, "BUSINESS_OBJECT_PAGE_RELATION_INVALID");
        var candidate = candidates.get(item.operationId());
        if (candidate == null || !candidate.compatibleOperationCode().equals(item.operationCode())
            || !seen.add(item.operationId()))
          fail(400, "BUSINESS_OBJECT_PAGE_RELATION_INVALID");
        normalized.add(new PageRelationship(item.operationCode(), item.operationId()));
      }
      var disabled = candidates.keySet().stream().filter(id -> !seen.contains(id)).sorted().toList();
      if (revision == -1) {
        if (store.createPageRelationships(type, codec.encode(normalized), codec.encode(disabled), c.actorId()) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (store.updatePageRelationships(codec.encode(normalized), codec.encode(disabled), c.actorId(), type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, "PAGE_RELATION_SAVED");
    });
  }

  /** 按操作独立启停入口；不提供批量解除，所有禁用操作必须留下受控原因。 */
  void controlPage(Context c, String type, long revision, String operation, boolean enabled, String reason) {
    catalog.requirePlatform(c);
    if (reason == null || reason.isBlank() || reason.length() > 200)
      fail(400, "BUSINESS_OBJECT_CONTROL_REASON_REQUIRED");
    var candidate = pageCandidates(type).stream().filter(p -> p.operationId().equals(operation)).findFirst()
        .orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_PAGE_OPERATION_INVALID"));
    transaction.run(() -> {
      var list = new ArrayList<>(relationships(type));
      list.removeIf(r -> r.operationId().equals(operation));
      if (enabled)
        list.add(new PageRelationship(candidate.compatibleOperationCode(), operation));
      savePageRelationships(c, type, revision, list);
      store.appendEntryControl(type, operation, enabled, reason.trim(), c.actorId());
    });
  }

  /** 页面业务命令执行前实时复核；撤掉平台关系后不能用旧按钮或旧配置绕过。 */
  void verifyPageOperation(Context c, String type, String code, String operation) {
    catalog.requireActive(c);
    catalog.action(type, code);
    if (operation == null || relationships(type).stream()
        .noneMatch(r -> r.operationCode().equals(code) && r.operationId().equals(operation)))
      fail(403, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
  }

  /** 平台管理命令提交前复核平台管理员身份及入口管控，不依赖租户成员关系。 */
  void verifyPlatformCommandEntry(Context c, String type, String code, String operation) {
    // 固定平台命令需要平台身份和目标操作权限。目录配置权只用于维护绑定。
    var declared = catalog.action(type, code);
    if (c.tenantId() != null || !platform.platformCommandAllowed(c, declared.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    if (operation == null
        || pageCandidates(type).stream().noneMatch(entry -> entry.compatibleOperationCode().equals(code)
            && entry.operationId().equals(operation) && entry.pageOperation().apiPath().startsWith("/bff/platform/"))
        || relationships(type).stream()
            .noneMatch(r -> r.operationCode().equals(code) && r.operationId().equals(operation)))
      fail(403, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
  }

  List<PageCandidate> pageCandidates(String type) {
    var result = new ArrayList<PageCandidate>();
    for (var action : catalog.descriptor(type).operations()) {
      if (action.pageOperation() != null)
        result.add(new PageCandidate(action.operationId(), action.operationCode(), action.permissionCode(),
            action.pageOperation()));
      for (var alias : action.aliases())
        result.add(new PageCandidate(alias.operationId(), action.operationCode(), action.permissionCode(),
            alias.pageOperation()));
    }
    return List.copyOf(result);
  }

  private Set<String> disabledOperations(String type) {
    var rows = store.disabledOperations(type);
    return rows.isEmpty() ? Set.of() : Set.copyOf(codec.operations(rows.getFirst().get("disabled_operations")));
  }

  List<PageRelationship> relationships(String type) {
    var disabled = disabledOperations(type);
    return pageCandidates(type).stream().filter(c -> !disabled.contains(c.operationId()))
        .map(c -> new PageRelationship(c.compatibleOperationCode(), c.operationId())).toList();
  }

  /** 租户目录投影有效入口；行为仍采用统一身份，禁用只影响对应入口。 */
  private Descriptor effectiveDescriptor(Descriptor d) {
    var relations = relationships(d.objectType());
    var actions = d.operations().stream()
        .map(a -> new Operation(a.operationCode(), a.nameZh(), a.nameEn(), a.permissionCode(), a.operationId(),
            relations.stream()
                .anyMatch(r -> r.operationCode().equals(a.operationCode()) && r.operationId().equals(a.operationId()))
                    ? a.pageOperation() : null,
            a.aliases().stream()
                .filter(alias -> relations.stream().anyMatch(
                    r -> r.operationCode().equals(a.operationCode()) && r.operationId().equals(alias.operationId())))
                .toList(),
            a.interaction()))
        .toList();
    return new Descriptor(d.objectType(), d.nameZh(), d.nameEn(), d.module(), d.version(), d.category(), d.fields(),
        actions, d.dataAccess(), d.codingFields());
  }

  /** 平台激活使用乐观锁；不自动向租户授权。 */
  void activate(Context c, String type, long revision, boolean enabled) {
    transaction.run(() -> {
      catalog.requirePlatform(c);
      catalog.descriptor(type);
      store.ensureType(type);
      if (store.updateTypeState(enabled, type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, "TYPE_STATE");
    });
  }

  /** 返回已配置授权，不读取平台租户明细；租户名称由平台现有目录提供。 */
  List<Map<String, Object>> grants(Context c, String type) {
    catalog.requirePlatform(c);
    catalog.descriptor(type);
    return store.tenantGrants(c.actorId(), type);
  }

  /** 平台按类型授权；仅允许开放可配置业务对象给租户，收回维护资格仍允许清理历史授权并保留历史实例。 */
  void grant(Context c, String type, String tenant, boolean enabled) {
    UUID.fromString(tenant);
    transaction.run(() -> {
      catalog.requirePlatform(c);
      catalog.descriptor(type);
      if (enabled && !catalog.tenantConfigurable(type))
        fail(409, "BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
      if (!platform.tenantExists(tenant))
        fail(404, "BUSINESS_OBJECT_TENANT_UNAVAILABLE");
      store.saveTenantGrant(tenant, type, enabled);
      catalog.audit(new Context(tenant, c.actorId(), c.requestId()), type, "TENANT_GRANT");
    });
  }
}
