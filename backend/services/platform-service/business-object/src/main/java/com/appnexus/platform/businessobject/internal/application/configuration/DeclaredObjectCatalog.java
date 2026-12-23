package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.workflow.WorkflowContext;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules.GovernanceTier;
import com.appnexus.platform.businessobject.port.CatalogGovernancePort;
import java.util.*;

/**
 * 启动期已校验的业务对象声明索引与共享访问守卫。
 * <p>集中持有唯一 Provider 派生的元数据、关系图、创建端口与协作链接，避免多个用例服务重复解析或状态漂移。
 */
final class DeclaredObjectCatalog {
  final Map<String, Descriptor> types;
  /** 复用执行服务的原 Provider，不按名称、权限码或页面是否可见推测执行方式。 */
  final Map<String, Provider> executionProviders;
  final Map<String, List<ObjectRelation>> relations = new TreeMap<>();
  final Map<String, CreationPort> creations = new TreeMap<>();
  final Map<String, RecordLink> links = new HashMap<>();
  /** 仅登记提供真实后台执行器的来源；普通关联命令不自动成为事件节点。 */
  final Map<String, PreparationLink> preparations = new HashMap<>();

  private final CatalogGovernancePort store;
  private final BusinessObjectPlatform platform;

  /**
   * 校验并冻结全部对象声明，发现重复声明、非法契约或循环关系时阻止启动。
   *
   * @param store     固定目录治理存储子端口
   * @param platform  可信平台授权端口
   * @param providers 全仓唯一业务对象提供者列表
   */
  DeclaredObjectCatalog(CatalogGovernancePort store, BusinessObjectPlatform platform, List<Provider> providers) {
    this.store = store;
    this.platform = platform;
    var map = new TreeMap<String, Descriptor>();
    var owners = new HashMap<String, Provider>();
    var contractCodes = new HashSet<String>();
    var dataSchemas = new HashMap<String, com.appnexus.contracts.data.DataContract>();
    for (var p : providers) {
      var d = p.descriptor();
      if (d.objectType() == null || !d.objectType().matches("[A-Za-z][A-Za-z0-9_]{0,63}") || d.version() < 1
          || map.put(d.objectType(), d) != null)
        throw new IllegalArgumentException("BUSINESS_OBJECT_DESCRIPTOR_INVALID");
      owners.put(d.objectType(), p);
      var keys = new HashSet<String>();
      for (var f : d.fields())
        if (!keys.add(f.key()) || !FieldType.isValid(f.type()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_FIELD_INVALID");
      // 专用 API 操作允许空公共能力；保存绑定和执行仍必须命中实际声明的服务，不能默认补 BUSINESS。
      var actions = new HashSet<String>();
      var supportedCatalogServices = EnumSet.of(
          InteractionContract.Service.BUSINESS,
          InteractionContract.Service.WORKFLOW,
          InteractionContract.Service.PRINT);
      for (var a : d.operations())
        if (a.operationCode() == null || !a.operationCode().matches("[a-zA-Z][a-zA-Z0-9_-]{0,63}")
            || !actions.add(a.operationCode()) || a.permissionCode() == null
            || (a.permissionCode().isBlank() && !a.supportedServiceTypes().isEmpty())
            || !a.operationId().equals(d.objectType() + "." + a.operationCode())
            || !supportedCatalogServices.containsAll(a.supportedServiceTypes()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_ACTION_INVALID");
      // 已迁移的对象必须完整覆盖自身操作；存量未迁移状态由空 Optional 单独表示。
      p.fieldModel().ifPresent(model -> {
        if (!model.operations().keySet().equals(actions))
          throw new IllegalArgumentException("BUSINESS_OBJECT_FIELD_OPERATIONS_INVALID:" + d.objectType());
      });
      // 同身份数据契约不可由不同业务提供者悄悄覆盖；部署即拒绝冲突声明。
      for (var action : d.operations())
        for (var capability : action.interaction().capabilities()) {
          var schema = capability.schema();
          var prior = dataSchemas.putIfAbsent(schema.code() + ":" + schema.version(), schema);
          if (prior != null && !prior.equals(schema))
            throw new IllegalArgumentException("DATA_CONTRACT_SCHEMA_CONFLICT");
        }
      var operations = new HashSet<String>();
      for (var a : d.operations()) {
        if (!a.interaction().objectType().equals(d.objectType()) || !contractCodes.add(a.interaction().code()))
          throw new IllegalArgumentException("INTERACTION_IDENTITY_INVALID");
        if (!operations.add(a.operationId()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_PAGE_OPERATION_INVALID");
        for (var alias : a.aliases())
          if (alias.operationId() == null || alias.operationId().isBlank() || alias.pageOperation() == null
              || !operations.add(alias.operationId()))
            throw new IllegalArgumentException("BUSINESS_OBJECT_PAGE_OPERATION_INVALID");
        if (a.supportedServiceTypes().contains(InteractionContract.Service.PRINT)
            && (a.printing() == null || a.printing().dataContract() == null || a.printing().dataContract().isBlank()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_PRINT_CONTRACT_REQUIRED");
      }
      for (var a : d.operations())
        if (a.supportedServiceTypes().contains(InteractionContract.Service.WORKFLOW)) {
          var contract = approval(d, a);
          if (contract.purpose() == null || !contract.purpose().matches("[A-Za-z][A-Za-z0-9_]{0,63}")
              || contract.entry() == null || contract.entry().isBlank() || contract.outcomes().isEmpty())
            throw new IllegalArgumentException("BUSINESS_OBJECT_APPROVAL_CONTRACT_REQUIRED");
        }
    }
    types = Map.copyOf(map);
    executionProviders = Map.copyOf(owners);
    for (var p : providers) {
      var owner = p.descriptor().objectType();
      var declared = new ArrayList<>(p.relations());
      var creation = BusinessObjectCapabilities.creationPort(p).orElse(null);
      // 主档父级键已经在创建契约中声明，目录仅派生引用，避免二次维护。
      if (creation != null && !creation.schema().parent().isEmpty()) {
        var parent = creation.schema().parent();
        if (types.containsKey(parent))
          declared.add(new ObjectRelation(parent, RelationKind.REFERENCE,
              Cardinality.ONE, true, "parentCode", "list", Withdrawal.RESTRICT));
      }
      if (!declared.isEmpty()) relations.put(owner, List.copyOf(declared));
      if (creation != null) creations.put(owner, creation);
      var link = BusinessObjectCapabilities.recordLink(p).orElse(null);
      if (link != null) {
        var source = p.descriptor();
        for (var rule : link.prerequisiteOutcomes().entrySet()) {
          if (source.operations().stream().filter(op -> op.operationId().equals(rule.getKey()))
              .flatMap(op -> op.interaction().capabilities().stream())
              .noneMatch(cap -> cap.service() == InteractionContract.Service.WORKFLOW
                  && cap.outcomeStates().containsKey(rule.getValue())))
            throw new IllegalStateException("OBJECT_LINK_OUTCOME_INVALID");
        }
        links.put(source.objectType(), link);
      }
      if (link instanceof PreparationLink events) {
        if (events.eventCode() == null || !events.eventCode().matches("[a-z][a-zA-Z0-9_]{0,59}")
            || events.preparationTargets().isEmpty())
          throw new IllegalStateException("OBJECT_EVENT_CONTRACT_INVALID");
        var input = events.preparationInput();
        if (input == null || !input.kind().equals(events.preparationFields().get(input.defaultSource())))
          throw new IllegalStateException("OBJECT_EVENT_INPUT_INVALID");
        preparations.put(owner, events);
      }
    }
    validateRelations();
  }

  /** 启动时拒绝未知目标、重复关系、循环包含及跨聚合无终止的派生环。 */
  private void validateRelations() {
    for (var entry : relations.entrySet()) {
      var seen = new HashSet<String>();
      for (var relation : entry.getValue()) {
        var target = types.get(relation.target());
        if (target == null || target.operations().stream().noneMatch(op -> op.operationCode().equals(relation.targetOperation()))
            || !seen.add(relation.kind() + "/" + relation.target() + "/" + relation.keySource()))
          throw new IllegalStateException("OBJECT_RELATION_TARGET_INVALID:" + entry.getKey());
      }
    }
    var visited = new HashSet<String>();
    for (var type : relations.keySet()) visitRelation(type, new HashSet<>(), visited);
  }

  private void visitRelation(String type, Set<String> path, Set<String> visited) {
    if (visited.contains(type)) return;
    if (!path.add(type)) throw new IllegalStateException("OBJECT_RELATION_CYCLE:" + type);
    for (var relation : relations.getOrDefault(type, List.of()))
      if (relation.kind() != RelationKind.REFERENCE) visitRelation(relation.target(), path, visited);
    path.remove(type);
    visited.add(type);
  }

  GovernanceTier tier(String type) {
    return ObjectGovernanceRules.tier(executionProviders.get(type));
  }

  boolean tenantConfigurable(String type) {
    return ObjectGovernanceRules.tenantConfigurable(executionProviders.get(type));
  }

  Descriptor descriptor(String type) {
    var d = types.get(type);
    if (d == null) fail(404, "BUSINESS_OBJECT_TYPE_UNAVAILABLE");
    return d;
  }

  Operation action(String type, String operationCode) {
    return descriptor(type).operations().stream().filter(a -> a.operationCode().equals(operationCode)).findFirst()
        .orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_ACTION_INVALID"));
  }

  /** 审批视图只能从当前行为的统一交互声明生成，不从业务对象或其他行为推断。 */
  ApprovalContract approval(Descriptor d, Operation a) {
    return Objects.requireNonNull(a.approval(), "INTERACTION_WORKFLOW_CONTRACT_REQUIRED");
  }

  void enabled(String type) {
    if (!Boolean.TRUE.equals(store.typeEnabled(type))) fail(409, "BUSINESS_OBJECT_TYPE_DISABLED");
  }

  /** 仅查询历史授权事实，配置主体还须校验层级；停用时仍允许维护草稿。 */
  boolean granted(String tenant, String type) {
    return Boolean.TRUE.equals(store.tenantGranted(tenant, type));
  }

  /** 配置主体限定为已授权 L3，历史授权不能让降级对象继续进入配置接口。 */
  void manage(Context c, String type) {
    requireReference(c, type);
    if (!tenantConfigurable(type)) fail(409, "BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
  }

  /** 编排引用目标仅校验管理身份、非系统域与有效授权，不授予目标配置权。 */
  void requireReference(Context c, String type) {
    requireManager(c);
    descriptor(type);
    if (tier(type) == GovernanceTier.SYSTEM_RESOURCE || !granted(c.tenantId(), type))
      fail(403, "BUSINESS_OBJECT_CONFIGURATION_DENIED");
  }

  void requireManager(Context c) {
    if (!platform.tenantAdministrator(c)) fail(403, "BUSINESS_OBJECT_CONFIGURATION_DENIED");
  }

  void requirePlatform(Context c) {
    if (!platform.platformAdministrator(c.actorId())) fail(403, "BUSINESS_OBJECT_PLATFORM_DENIED");
  }

  void requireActive(Context c) {
    if (!platform.active(c)) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
  }

  WorkflowContext wc(Context c) {
    return new WorkflowContext(c.tenantId(), c.actorId(), c.requestId());
  }

  void audit(Context c, String type, String action) {
    store.appendAudit(c.tenantId(), c.actorId(), type, action);
  }

  static void fail(int status, String code) {
    throw new Rejection(status, code);
  }
}
