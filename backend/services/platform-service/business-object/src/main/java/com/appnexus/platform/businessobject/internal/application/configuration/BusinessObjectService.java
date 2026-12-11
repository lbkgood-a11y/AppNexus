package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.platform.businessobject.port.*;
import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.workflow.*;
import static com.appnexus.platform.businessobject.internal.domain.configuration.ConfigurationRules.*;
import java.util.*;
import java.util.function.Supplier;

/** 业务对象配置与绑定解析；不读取业务表、不执行业务动作，所有租户语句显式限定可信租户。 */
public final class BusinessObjectService implements com.appnexus.platform.businessobject.BusinessObjectManagement {
  /** 从唯一业务声明生成交互目录；无消息执行器时不生成可绑定的消息能力。 */
  @Override
  public List<InteractionContract> contracts() {
    return types.values().stream().flatMap(d -> d.operations().stream()).map(Operation::interaction)
        .sorted(Comparator.comparing(InteractionContract::code)).toList();
  }

  private Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing = () -> null;

  /** 延迟装配公开打印目录，关闭打印不应影响纯直接行为。 */
  public void printing(Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing) {
    this.printing = printing;
  }

  /** 返回行为投影契约兼容场景，配置管理授权与打印数据读取权分离。 */
  public List<com.appnexus.contracts.printing.BusinessPrinting.Scene> scenes(Context c, String type, String code) {
    manage(c, type);
    var a = action(type, code);
    if (a.printing() == null)
      return List.of();
    var port = printing.get();
    if (port == null)
      return List.of();
    return port.scenes(new com.appnexus.contracts.printing.PrintContext(c.tenantId(), c.actorId(), c.requestId()),
        a.printing().dataContract());
  }

  private final ConfigurationStore store;
  private final ConfigurationTransaction transaction;
  private final BusinessObjectPlatform platform;
  private final Supplier<WorkflowDefinitionCatalog> workflows;
  private final Map<String, Descriptor> types;
  /** 复用执行服务的原 Provider，不按名称、权限码或页面是否可见推测执行方式。 */
  private final Map<String, Provider> executionProviders;
  private final Map<String,List<ObjectRelation>> relations=new TreeMap<>();
  private final ConfigurationCodec codec;

  /** 检查实际发布依赖，不创建解析或业务任务，配置管理者不能借检查读取业务对象原文。 */
  public List<Check> readiness(Context c, String type) {
    manage(c, type);
    var d = descriptor(type);
    var result = new ArrayList<Check>();
    boolean enabled = Boolean.TRUE.equals(store.typeEnabled(type));
    var owner = executionProviders.get(type);
    var commands = owner.commandOperations();
    var entries = relationships(type);
    // 专用 API 和类型化命令均不走绑定解析。只在存在通用用户操作时查询当前租户的发布快照。
    boolean needsBindings = d.operations().stream().anyMatch(a -> requiresBinding(a, commands));
    var rows = needsBindings ? store.publishedConfigurationState(c.tenantId(), type) : List.<Map<String,Object>>of();
    boolean stale = !rows.isEmpty() && !Objects.equals(d.version(),
        store.descriptorVersion(c.tenantId(), type, rows.getFirst().get("published_version")));
    var bindings = rows.isEmpty() || stale ? List.<Binding>of()
        : connected(type, bindings(rows.getFirst().get("published")));
    for (var a : d.operations()) {
      String code = a.operationCode();
      result.add(new Check(code, "STATIC", "TYPE_ENABLED", enabled, type));
      // 必须使用未经过禁用过滤的原声明。主入口或别名任一可用即满足行为级检查。
      boolean declared = a.pageOperation() != null || !a.aliases().isEmpty();
      boolean connected = entries.stream().anyMatch(entry -> entry.operationCode().equals(code));
      result.add(new Check(code, "STATIC", "PAGE_RELATION", !declared ? CheckStatus.NOT_APPLICABLE
          : connected ? CheckStatus.PASSED : CheckStatus.FAILED, a.operationId()));
      if (commands.contains(code)) {
        var runtime = owner.commandRuntime();
        if (runtime == null || runtime.inputTypes().get(code) == null)
          result.add(new Check(code, "STATIC", "COMMAND_UNAVAILABLE", false, a.operationId()));
      }
      if (!requiresBinding(a, commands)) {
        result.add(new Check(code, "STATIC", "PUBLISHED_BINDING", CheckStatus.NOT_APPLICABLE, type));
        continue;
      }
      var selected = bindings.stream().filter(b -> b.operationCode().equals(code)).toList();
      // 与运行解析保持版本和服务边界一致；静态诊断不模拟具体记录的条件命中。
      boolean incompatible = stale || selected.stream().anyMatch(b -> !a.supportedServices().contains(b.service()));
      var status = incompatible ? CheckStatus.FAILED : selected.isEmpty()
          ? CheckStatus.PENDING_CONFIGURATION : CheckStatus.PASSED;
      result.add(new Check(code, "STATIC", "PUBLISHED_BINDING", status, type));
      if (status != CheckStatus.PASSED) continue;
      for (var b : selected) {
        if (b.service().equals("WORKFLOW"))
          result.add(new Check(a.operationCode(), "STATIC", "WORKFLOW_VERSION",
              options(c, type, a.operationCode()).stream()
                  .anyMatch(o -> o.id().equals(b.definitionId()) && o.version() == b.definitionVersion()),
              b.definitionId() + ":" + b.definitionVersion()));
        if (b.service().equals("PRINT")) {
          result.add(new Check(a.operationCode(), "STATIC", "PRINT_SCENE",
              scenes(c, type, a.operationCode()).stream().anyMatch(s -> s.code().equals(b.sceneCode())),
              b.sceneCode()));
          var port = printing.get();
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

  /**
   * 类型化命令优先于公共执行，空能力明确表示专用接口；非用户触发不接受页面绑定。
   * @param operation 唯一 Provider 中的原始操作
   * @param commands 与执行分派共用的类型化命令集合
   * @return 是否必须检查租户发布绑定，包含显式 BUSINESS 服务
   */
  private static boolean requiresBinding(Operation operation, Set<String> commands) {
    return !commands.contains(operation.operationCode())
        && operation.interaction().trigger() == InteractionContract.Trigger.USER_ACTION
        && !operation.supportedServices().isEmpty();
  }

  /**
   * 装配纯应用用例；重复声明阻止启动，延迟目录避免装配循环。
   * 
   * @param store       固定对象配置存储端口，与事务共用数据源
   * @param transaction 整个配置用例事务；嵌套调用必须加入现有事务
   * @param codec       版本化配置快照编解码端口，不暴露 JSON 框架
   * @param platform    可信平台授权端口，每次执行重新复核
   * @param workflows   延迟工作流目录，关闭时允许返回 null
   * @param providers   唯一业务对象声明集合，重复及冲突启动即拒绝
   */
  public BusinessObjectService(ConfigurationStore store, ConfigurationTransaction transaction, ConfigurationCodec codec,
      BusinessObjectPlatform platform,
      Supplier<WorkflowDefinitionCatalog> workflows, List<Provider> providers) {
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
    this.workflows = workflows;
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
        if (!keys.add(f.key()) || !Set.of("TEXT", "NUMBER", "BOOLEAN").contains(f.type()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_FIELD_INVALID");
      // 专用API操作允许空公共能力；保存绑定和执行仍必须命中实际声明的服务，不能默认补BUSINESS。
      var actions = new HashSet<String>();
      for (var a : d.operations())
        if (a.operationCode() == null || !a.operationCode().matches("[a-zA-Z][a-zA-Z0-9_-]{0,63}")
            || !actions.add(a.operationCode()) || a.permissionCode() == null
            || (a.permissionCode().isBlank() && !a.supportedServices().isEmpty())
            || !a.operationId().equals(d.objectType() + "." + a.operationCode())
            || !Set.of("BUSINESS", "WORKFLOW", "PRINT").containsAll(a.supportedServices()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_ACTION_INVALID");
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
        if (a.supportedServices().contains("PRINT")
            && (a.printing() == null || a.printing().dataContract() == null || a.printing().dataContract().isBlank()))
          throw new IllegalArgumentException("BUSINESS_OBJECT_PRINT_CONTRACT_REQUIRED");
      }
      for (var a : d.operations())
        if (a.supportedServices().contains("WORKFLOW")) {
          var contract = approval(d, a);
          if (contract.purpose() == null || !contract.purpose().matches("[A-Za-z][A-Za-z0-9_]{0,63}")
              || contract.entry() == null || contract.entry().isBlank() || contract.outcomes().isEmpty())
            throw new IllegalArgumentException("BUSINESS_OBJECT_APPROVAL_CONTRACT_REQUIRED");
        }
    }
    types = Map.copyOf(map);
    executionProviders = Map.copyOf(owners);
    for(var p:providers){
      var owner=p.descriptor().objectType();
      var declared=new ArrayList<>(p.relations());
      var creation=p.creationPort();
      // 主档父级键已经在创建契约中声明，目录仅派生引用，避免二次维护。
      if(creation!=null&&!creation.schema().parent().isEmpty()){
        var parent=creation.schema().parent();
        if(types.containsKey(parent))declared.add(new ObjectRelation(parent,RelationKind.REFERENCE,
            Cardinality.ONE,true,"parentCode","list",Withdrawal.RESTRICT));
      }
      if(!declared.isEmpty())relations.put(owner,List.copyOf(declared));
      if(creation!=null)creations.put(p.descriptor().objectType(),creation);
      var link=p.recordLink();
      if(link!=null){
        var source=p.descriptor();
        for(var rule:link.prerequisiteOutcomes().entrySet()){
          if(source.operations().stream().filter(op->op.operationId().equals(rule.getKey()))
              .flatMap(op->op.interaction().capabilities().stream())
              .noneMatch(cap->cap.service()==InteractionContract.Service.WORKFLOW&&cap.outcomeStates().containsKey(rule.getValue())))
            throw new IllegalStateException("OBJECT_LINK_OUTCOME_INVALID");
        }
        links.put(source.objectType(),link);
      }
      if(link instanceof PreparationLink events){
        if(events.eventCode()==null||!events.eventCode().matches("[a-z][a-zA-Z0-9_]{0,59}")||events.preparationTargets().isEmpty())
          throw new IllegalStateException("OBJECT_EVENT_CONTRACT_INVALID");
        var input=events.preparationInput();
        if(input==null||!input.kind().equals(events.preparationFields().get(input.defaultSource())))
          throw new IllegalStateException("OBJECT_EVENT_INPUT_INVALID");
        preparations.put(p.descriptor().objectType(),events);
      }
    }
    validateRelations();
  }

  /** 启动时拒绝未知目标、重复关系、循环包含及跨聚合无终止的派生环。 */
  private void validateRelations(){
    for(var entry:relations.entrySet()){
      var seen=new HashSet<String>();
      for(var relation:entry.getValue()){
        var target=types.get(relation.target());
        if(target==null||target.operations().stream().noneMatch(op->op.operationCode().equals(relation.targetOperation()))
            ||!seen.add(relation.kind()+"/"+relation.target()+"/"+relation.keySource()))
          throw new IllegalStateException("OBJECT_RELATION_TARGET_INVALID:"+entry.getKey());
      }
    }
    var visited=new HashSet<String>();
    for(var type:relations.keySet())visitRelation(type,new HashSet<>(),visited);
  }

  private void visitRelation(String type,Set<String> path,Set<String> visited){
    if(visited.contains(type))return;
    if(!path.add(type))throw new IllegalStateException("OBJECT_RELATION_CYCLE:"+type);
    for(var relation:relations.getOrDefault(type,List.of()))
      if(relation.kind()!=RelationKind.REFERENCE)visitRelation(relation.target(),path,visited);
    path.remove(type);visited.add(type);
  }

  /** 同一个投影生成正反向视图，两端均须可见，绝不以来源授权代替目标准入。 */
  private List<Map<String,Object>> visibleRelations(String type,Set<String> visible){
    var result=new ArrayList<Map<String,Object>>();
    relations.forEach((source,items)->{
      if(!visible.contains(source))return;
      for(var relation:items){
        String target=relation.target();
        if(!visible.contains(target)||!type.equals(source)&&!type.equals(target))continue;
        result.add(Map.of("source",source,"sourceVersion",types.get(source).version(),"target",target,
            "targetVersion",types.get(target).version(),"definition",relation,
            "authorizedOperation",action(target,relation.targetOperation()).operationId(),
            "writeOwner",relation.kind()==RelationKind.REFERENCE?source:target,
            "direction",type.equals(source)?"OUT":"IN"));
      }
    });
    return List.copyOf(result);
  }

  /** 管理目录；租户可见全部已授权类型并明确展示启停状态，避免授权成功后被运行开关静默隐藏。 */
  public List<Map<String, Object>> catalog(Context c, boolean global) {
    if (global)
      requirePlatform(c);
    else
      requireManager(c);
    var visible=types.keySet().stream().filter(type->global||granted(c.tenantId(),type))
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
    return types.values().stream().sorted(Comparator.comparing(Descriptor::objectType))
        .filter(d -> visible.contains(d.objectType()))
        .map(d -> {
          var state = store.typeState(d.objectType());
          return Map.<String, Object>of("descriptor", global ? d : effectiveDescriptor(d), "relations",visibleRelations(d.objectType(),visible),"enabled",
              !state.isEmpty() && Boolean.TRUE.equals(state.getFirst().get("enabled")),
              "revision", state.isEmpty() ? 0L : state.getFirst().get("revision"));
        }).toList();
  }

  /** 已接入操作与管控状态；revision=-1 为无覆盖记录，代码登记自动生效。 */
  public Map<String, Object> pageRelationships(Context c, String type) {
    requirePlatform(c);
    descriptor(type);
    var rows = store.pageRelationshipState(type);
    return Map.of("revision", rows.isEmpty() ? -1L : rows.getFirst().get("revision"), "relationships",
        relationships(type), "candidates", pageCandidates(type));
  }

  /**
   * 内部迁移及管控辅助：将有效入口集合转换为禁用覆盖；HTTP 不开放关系编辑。
   * 
   * @param revision 首次 -1，后续原样回传读取版本；空集合表示显式关闭所有页面入口
   * @param list     当前完整关系集，不是增量；最多 100 项，不改变业务接口和权限
   */
  public void savePageRelationships(Context c, String type, long revision, List<PageRelationship> list) {
    transaction.run(() -> {
      requirePlatform(c);
      descriptor(type);
      if (list == null || list.size() > 100)
        fail(400, "BUSINESS_OBJECT_PAGE_RELATION_INVALID");
      var candidates = pageCandidates(type);
      var used = new HashSet<String>();
      for (var relation : list) {
        if (relation == null || !used.add(relation.operationId())
            || candidates.stream().noneMatch(candidate -> candidate.operationId().equals(relation.operationId())
                && candidate.compatibleOperationCode().equals(relation.operationCode())))
          fail(400, "BUSINESS_OBJECT_PAGE_RELATION_INVALID");
      }
      var disabled = candidates.stream()
          .filter(candidate -> list.stream().noneMatch(r -> r.operationId().equals(candidate.operationId())))
          .map(PageCandidate::operationId).toList();
      if (revision == -1) {
        if (store.createPageRelationships(type, write(list), write(disabled), c.actorId()) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (store.updatePageRelationships(write(list), write(disabled), c.actorId(), type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c, type, "PAGE_RELATION_SAVED");
    });
  }

  /**
   * 独立入口启停控制；关系本身不可编辑，不影响历史结果回调。
   * 
   * @param revision  读取的控制版本，首次为 -1；并发更新拒绝覆盖
   * @param operation 代码登记的操作编码，不接受任意页面或接口
   * @param enabled   是否允许新命令；启用仍受租户、权限和业务状态约束
   * @param reason    必填管控原因，最多 200 字；不得包含业务原文或敏感数据
   */
  public void controlPage(Context c, String type, long revision, String operation, boolean enabled, String reason) {
    requirePlatform(c);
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
  @Override
  public void verifyPageOperation(Context c, String type, String code, String operation) {
    requireActive(c);
    action(type, code);
    if (relationships(type).stream()
        .noneMatch(r -> r.operationCode().equals(code) && r.operationId().equals(operation)))
      fail(403, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
  }

  @Override
  public void verifyPlatformCommandEntry(Context c, String type, String code, String operation) {
    var declared = action(type, code);
    if (c.tenantId() != null || !platform.platformCommandAllowed(c, declared.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    if (pageCandidates(type).stream().noneMatch(entry -> entry.compatibleOperationCode().equals(code)
        && entry.operationId().equals(operation) && entry.pageOperation().apiPath().startsWith("/bff/platform/"))
        || relationships(type).stream()
            .noneMatch(entry -> entry.operationCode().equals(code) && entry.operationId().equals(operation)))
      fail(403, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
  }

  private List<PageCandidate> pageCandidates(String type) {
    var result = new ArrayList<PageCandidate>();
    for (var a : descriptor(type).operations()) {
      if (a.pageOperation() != null)
        result.add(new PageCandidate(a.operationId(), a.operationCode(), a.permissionCode(), a.pageOperation()));
      for (var alias : a.aliases())
        result
            .add(new PageCandidate(alias.operationId(), a.operationCode(), a.permissionCode(), alias.pageOperation()));
    }
    return List.copyOf(result);
  }

  /** 代码登记自动建立关系，平台仅应用禁用覆盖；未保存控制记录时所有真实入口可用。 */
  private List<PageRelationship> relationships(String type) {
    var rows = store.disabledOperations(type);
    List<String> disabled = rows.isEmpty() ? List.of() : codec.operations(rows.getFirst().get("disabled_operations"));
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
                    ? a.pageOperation()
                    : null,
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
  public void activate(Context c, String type, long revision, boolean enabled) {
    transaction.run(() -> {
      requirePlatform(c);
      descriptor(type);
      store.ensureType(type);
      if (store.updateTypeState(enabled, type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c, type, "TYPE_STATE");
    });
  }

  /** 返回已配置授权，不读取平台租户明细；租户名称由平台现有目录提供。 */
  public List<Map<String, Object>> grants(Context c, String type) {
    requirePlatform(c);
    descriptor(type);
    return store.tenantGrants(type);
  }

  /** 平台按类型授权；收回维护资格保留已发布绑定，不清除历史实例。 */
  public void grant(Context c, String type, String tenant, boolean enabled) {
    UUID.fromString(tenant);
    transaction.run(() -> {
      requirePlatform(c);
      descriptor(type);
      if (!platform.tenantExists(tenant))
        fail(404, "BUSINESS_OBJECT_TENANT_UNAVAILABLE");
      store.saveTenantGrant(tenant, type, enabled);
      audit(new Context(tenant, c.actorId(), c.requestId()), type, "TENANT_GRANT");
    });
  }

  /** 当前草稿及发布信息；首次尚未保存时 revision=-1。 */
  public Map<String, Object> configuration(Context c, String type) {
    manage(c, type);
    var rows = store.configuration(c.tenantId(), type);
    if (rows.isEmpty())
      return Map.of("revision", -1, "publishedVersion", 0, "bindings", List.of());
    var r = rows.getFirst();
    return Map.of("revision", r.get("revision"), "publishedVersion", r.get("published_version"), "bindings",
        connected(type, bindings(r.get("draft"))));
  }

  /** 按行为读取兼容审批目录；仅 BUSINESS 行为不要求工作流可用。 */
  public List<WorkflowDefinitionCatalog.Option> options(Context c, String type, String operationCode) {
    manage(c, type);
    var d = descriptor(type);
    var action = action(type, operationCode);
    if (!action.supportedServices().contains("WORKFLOW"))
      return List.of();
    var contract = approval(d, action);
    var port = workflows.get();
    if (port == null)
      return List.of();
    return port.published(wc(c), type, contract.purpose(), contract.entry(), contract.outcomes());
  }

  /** 保存只更新草稿；revision=-1 仅首次，绑定上限 50、每条条件最多 10 项，防止无界配置。 */
  public void save(Context c, String type, long revision, List<Binding> list) {
    transaction.run(() -> {
      manage(c, type);
      var normalized = connected(type, list);
      validate(c, type, normalized);
      if (revision == -1) {
        if (store.createDraft(c.tenantId(), type, write(normalized)) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (store.updateDraft(write(normalized), c.tenantId(), type, revision) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c, type, "DRAFT_SAVED");
    });
  }

  /** 复用原用例的 REQUIRED 事务和逐项授权，异常必须传播给最外层事务。 */
  @Override public void release(Context c,String type,Release input){
    transaction.run(()->{
      manage(c,type);
      var plans=input.operations()==null?List.<OperationPlan>of():input.operations();
      if(plans.size()>sourceTriggers(type).size()||plans.stream().anyMatch(p->p==null||p.trigger()==null||!p.enabled())||
          plans.stream().map(OperationPlan::trigger).distinct().count()!=plans.size()||
          plans.isEmpty()&&input.creation()==null&&input.bindings()==null&&input.link()==null)
        fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      if(input.bindings()!=null){
        releasePermission(c,"save");releasePermission(c,"publish");
        save(c,type,input.revision(),input.bindings());
        publish(c,type,input.revision()+1);
      }
      if(input.creation()!=null){
        releasePermission(c,"publishCreation");
        publishCreation(c,type,input.creation());
      }
      if(!plans.isEmpty())releasePermission(c,"publishOperations");
      for(var plan:plans.stream().sorted(Comparator.comparing(OperationPlan::trigger)).toList())
        publishOperations(c,type,plan);
      if(input.link()!=null){
        if(!"_link".equals(input.link().fieldKey()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        releasePermission(c,"configureStudio");
        configureStudio(c,type,input.link());
      }
    });
  }

  /** 批次权限不能替代各分区的操作与页面准入。 */
  private void releasePermission(Context c,String code){
    var op=action("BusinessObject",code);
    verifyPageOperation(c,"BusinessObject",code,op.operationId());
    if(!platform.operationAllowed(c,op.operationId(),op.permissionCode()))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
  }

  /** 原子发布并保留历史；运行中实例不读取最新映射。 */
  public void publish(Context c, String type, long revision) {
    transaction.run(() -> {
      manage(c, type);
      var rows = store.lockConfiguration(c.tenantId(), type);
      if (rows.isEmpty() || ((Number) rows.getFirst().get("revision")).longValue() != revision)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      var r = rows.getFirst();
      var list = connected(type, bindings(r.get("draft")));
      validate(c, type, list);
      int version = ((Number) r.get("published_version")).intValue() + 1;
      store.appendConfigurationVersion(c.tenantId(), type, version, descriptor(type).version(), write(list),
          c.actorId());
      store.publishConfiguration(write(list), write(list), version, c.tenantId(), type);
      audit(c, type, "PUBLISHED");
    });
  }

  /** 每种已登记业务行为独立选择策略；共享权限码不能代替行为隔离。 */
  @Override
  public Resolution resolveOperation(Context c, String type, String operationCode, String object, long basis,
      Map<String, String> facts) {
    action(type, operationCode);
    UUID.fromString(c.requestId());
    UUID.fromString(object);
    if (basis < 0)
      fail(400, "BUSINESS_OBJECT_BASIS_INVALID");
    requireActive(c);
    checkFacts(descriptor(type), facts);
    return transaction.call(() -> {
      // 已解析请求也不能绕过紧急停用；完成业务的重放由业务业务对象状态直接返回。
      enabled(type);
      // 配置行共享锁固定发布版本；唯一键处理不同进程同请求的并发，冲突后重读原结果。
      var prior = store.resolutionByRequest(c.tenantId(), c.actorId(), c.requestId());
      if (!prior.isEmpty()) {
        var saved = check(c, prior.getFirst(), type, object, basis, facts);
        if (!saved.operationCode().equals(operationCode))
          fail(409, "BUSINESS_OBJECT_IDEMPOTENCY_CONFLICT");
        return saved;
      }
      var rows = store.sharePublishedConfiguration(c.tenantId(), type);
      if (rows.isEmpty())
        fail(409, "BUSINESS_OBJECT_FLOW_NOT_BOUND");
      var r = rows.getFirst();
      Integer descriptorVersion = store.descriptorVersion(c.tenantId(), type, r.get("published_version"));
      if (descriptorVersion == null || descriptorVersion != descriptor(type).version())
        fail(409, "BUSINESS_OBJECT_CONTRACT_CHANGED");
      var matches = matchingBindings(type, operationCode, r.get("published"), facts);
      if (matches.size() != 1)
        fail(409, matches.isEmpty() ? "BUSINESS_OBJECT_FLOW_NOT_MATCHED" : "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT");
      var b = matches.getFirst();
      store.createResolution(UUID.randomUUID().toString(), c.tenantId(), c.actorId(), c.requestId(), type, object,
          basis, r.get("published_version"), b.definitionId(),
          b.service().equals("WORKFLOW") ? b.definitionVersion() : null, write(new TreeMap<>(facts)), b.operationCode(),
          b.service(), b.sceneCode(),
          b.service().equals("PRINT") ? action(type, operationCode).printing().dataContract() : null);
      return check(c, store.requiredResolutionByRequest(c.tenantId(), c.actorId(), c.requestId()), type, object, basis,
          facts);
    });
  }

  /** 只读预检复用同一绑定过滤规则，不写入业务对象解析及幂等记录。 */
  @Override
  public String configurationStatus(Context c, String type, String code, Map<String, String> facts) {
    requireActive(c);
    action(type, code);
    checkFacts(descriptor(type), facts);
    if (!Boolean.TRUE.equals(store.typeEnabled(type)))
      return "TYPE_DISABLED";
    if (!granted(c.tenantId(), type))
      return "TENANT_NOT_GRANTED";
    var rows = store.publishedConfigurationState(c.tenantId(), type);
    if (rows.isEmpty())
      return "CONFIGURATION_NOT_PUBLISHED";
    var row = rows.getFirst();
    var version = store.descriptorVersion(c.tenantId(), type, row.get("published_version"));
    if (version == null || version != descriptor(type).version())
      return "CONTRACT_CHANGED";
    var matches = matchingBindings(type, code, row.get("published"), facts);
    if (matches.size() != 1)
      return matches.isEmpty() ? "CONFIGURATION_NOT_MATCHED" : "CONFIGURATION_AMBIGUOUS";
    var binding = matches.getFirst();
    if (binding.service().equals("WORKFLOW")) {
      var port = workflows.get();
      if (port == null)
        return "WORKFLOW_UNAVAILABLE";
      var contract = approval(descriptor(type), action(type, code));
      if (!port.available(wc(c), type, contract.purpose(), contract.entry(), contract.outcomes(),
          binding.definitionId(), binding.definitionVersion()))
        return "WORKFLOW_TARGET_INVALID";
    }
    if (binding.service().equals("PRINT")) {
      var port = printing.get();
      if (port == null)
        return "PRINT_UNAVAILABLE";
      var contract = action(type, code).printing();
      if (contract == null || !port.sceneAvailable(
          new com.appnexus.contracts.printing.PrintContext(c.tenantId(), c.actorId(), c.requestId()),
          contract.dataContract(), binding.sceneCode()))
        return "PRINT_TARGET_INVALID";
    }
    return "READY";
  }

  /**
   * 正式解析与只读预检共享唯一匹配规则，防止权限/状态允许但配置判定漂移。
   * 
   * @param type      已登记对象编码
   * @param code      对象内操作编码
   * @param published 当前读取的发布快照；正式执行由调用事务固定版本
   * @param facts     业务服务授权读取的非敏感条件事实
   * @return 全部匹配绑定；调用者必须拒绝零匹配及多匹配，不取第一条兜底
   */
  private List<Binding> matchingBindings(String type, String code, Object published, Map<String, String> facts) {
    var operation = action(type, code);
    return connected(type, bindings(published)).stream()
        .filter(binding -> binding.operationCode().equals(code)
            && operation.supportedServices().contains(binding.service()))
        .filter(
            binding -> binding.conditions().stream().allMatch(condition -> test(descriptor(type), condition, facts)))
        .toList();
  }

  @Override
  public Resolution verify(Context c, String id, String type, String object, long basis, Map<String, String> facts) {
    requireActive(c);
    enabled(type);
    var rows = store.resolutionById(c.tenantId(), c.actorId(), id);
    if (rows.isEmpty()) {
      fail(403, "BUSINESS_OBJECT_RESOLUTION_DENIED");
    }
    var result = check(c, rows.getFirst(), type, object, basis, facts);
    if (!result.service().equals("WORKFLOW"))
      fail(409, "BUSINESS_OBJECT_APPROVAL_REQUIRED");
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

  @Override
  public Resolution verifyApproval(Context c, String id, String type, String object, long basis,
      Map<String, String> facts, String purpose, String entry) {
    var result = verify(c, id, type, object, basis, facts);
    var contract = approval(descriptor(type), action(type, result.operationCode()));
    if (!contract.purpose().equals(purpose) || !contract.entry().equals(entry))
      fail(409, "BUSINESS_OBJECT_APPROVAL_CONTRACT_REQUIRED");
    return result;
  }

  private void validate(Context c, String type, List<Binding> list) {
    if (list == null || list.isEmpty() || list.size() > 50)
      fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
    var optionCache = new HashMap<String, List<WorkflowDefinitionCatalog.Option>>();
    var ids = new HashSet<String>();
    var signatures = new HashSet<String>();
    for (var b : list) {
      UUID.fromString(b.id());
      if (!ids.add(b.id()) || b.name() == null || b.name().isBlank() || b.name().length() > 100
          || b.conditions().size() > 10)
        fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
      var action = descriptor(type).operations().stream().filter(a -> a.operationCode().equals(b.operationCode()))
          .findFirst().orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_ACTION_INVALID"));
      // 策略属于行为，不属于按钮；至少一个入口可用即可维护，具体入口执行时独立复核。
      if (pageCandidates(type).stream().anyMatch(p -> p.compatibleOperationCode().equals(b.operationCode()))
          && relationships(type).stream().noneMatch(r -> r.operationCode().equals(b.operationCode())))
        fail(409, "BUSINESS_OBJECT_PAGE_RELATION_DISABLED");
      if (action.interaction().trigger() != InteractionContract.Trigger.USER_ACTION)
        fail(400, "INTERACTION_TRIGGER_UNSUPPORTED");
      if (!action.supportedServices().contains(b.service()))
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
      if (!signatures.add(b.operationCode() + ":" + write(b.conditions())))
        fail(409, "BUSINESS_OBJECT_FLOW_MATCH_CONFLICT");
      for (var condition : b.conditions()) {
        var field = descriptor(type).fields().stream().filter(f -> f.key().equals(condition.field())).findFirst()
            .orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_FIELD_INVALID"));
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
  private List<Binding> connected(String type, List<Binding> list) {
    if (list == null)
      fail(400, "BUSINESS_OBJECT_BINDINGS_INVALID");
    return list.stream().map(b -> {
      var action = descriptor(type).operations().stream().filter(a -> a.operationCode().equals(b.operationCode()))
          .findFirst().orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_ACTION_INVALID"));
      String operation = Objects.requireNonNull(b.operationId(), "INTERACTION_OPERATION_REQUIRED");
      if (!action.operationId().equals(operation)
          && action.aliases().stream().noneMatch(a -> a.operationId().equals(operation)))
        fail(400, "BUSINESS_OBJECT_PAGE_OPERATION_INVALID");
      return new Binding(b.id(), b.name(), b.definitionId(), b.definitionVersion(), b.conditions(), b.operationCode(),
          b.service(), action.operationId(), b.sceneCode());
    }).toList();
  }

  private Descriptor descriptor(String type) {
    var d = types.get(type);
    if (d == null)
      fail(404, "BUSINESS_OBJECT_TYPE_UNAVAILABLE");
    return d;
  }

  private Operation action(String type, String operationCode) {
    return descriptor(type).operations().stream().filter(a -> a.operationCode().equals(operationCode)).findFirst()
        .orElseThrow(() -> new Rejection(400, "BUSINESS_OBJECT_ACTION_INVALID"));
  }

  /** 审批视图只能从当前行为的统一交互声明生成，不从业务对象或其他行为推断。 */
  private ApprovalContract approval(Descriptor d, Operation a) {
    return Objects.requireNonNull(a.approval(), "INTERACTION_WORKFLOW_CONTRACT_REQUIRED");
  }

  private void enabled(String type) {
    if (!Boolean.TRUE.equals(store.typeEnabled(type)))
      fail(409, "BUSINESS_OBJECT_TYPE_DISABLED");
  }

  /** 配置资格仅由租户授权决定；类型启停在运行解析/启动时独立检查，允许预先维护未启用类型。 */
  private boolean granted(String tenant, String type) {
    return Boolean.TRUE.equals(store.tenantGranted(tenant, type));
  }

  private void manage(Context c, String type) {
    requireManager(c);
    descriptor(type);
    if (!granted(c.tenantId(), type))
      fail(403, "BUSINESS_OBJECT_CONFIGURATION_DENIED");
  }

  private void requireManager(Context c) {
    if (!platform.tenantAdministrator(c))
      fail(403, "BUSINESS_OBJECT_CONFIGURATION_DENIED");
  }

  private void requirePlatform(Context c) {
    if (!platform.platformAdministrator(c.actorId()))
      fail(403, "BUSINESS_OBJECT_PLATFORM_DENIED");
  }

  private void requireActive(Context c) {
    if (!platform.active(c))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
  }

  private WorkflowContext wc(Context c) {
    return new WorkflowContext(c.tenantId(), c.actorId(), c.requestId());
  }

  private void audit(Context c, String type, String action) {
    store.appendAudit(c.tenantId(), c.actorId(), type, action);
  }

  private List<Binding> bindings(Object value) {
    return codec.bindings(value);
  }

  private String write(Object value) {
    return codec.encode(value);
  }

  private static void fail(int status, String code) {
    throw new Rejection(status, code);
  }

  /** 当前业务配置许可与原单级键不可互换；记录许可只在原用例授权成功后签发。 */
  private void permit(Context c,String type,String record,boolean write){
    store.authorizeStudio(c.tenantId(),type,record,write,()->platform.tenantAdministrator(c)&&granted(c.tenantId(),type));
  }

  private final Map<String,RecordLink> links=new HashMap<>();
  /** 仅登记提供真实后台执行器的来源；普通关联命令不自动成为事件节点。 */
  private final Map<String,PreparationLink> preparations=new HashMap<>();

  /** 在运行准入之后取得可用事件端口，缺少执行器时拒绝投递。 */
  private PreparationLink eventLink(Context c,String type){
    if(requireTarget(c,type) instanceof PreparationLink link)return link;
    throw new Rejection(403,"BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
  }

  /** 仅投影通用执行器实际支持且由目标端口和对象共同声明的操作。 */
  private List<String> targetActions(String type){
    var port=creations.get(type);
    if(port==null)return List.of();
    var declared=descriptor(type).operations().stream().map(Operation::operationCode).collect(java.util.stream.Collectors.toSet());
    return port.targetOperations().stream().filter(Set.of("create","update","setStatus")::contains)
        .filter(declared::contains).filter(code->!"update".equals(code)||!port.updateInputs().isEmpty()).sorted().toList();
  }

  /** 统一操作元数据来自原 Provider，节点发现不产生运行许可。 */
  private Map<String,Object> nodeContract(Operation op){
    var contract=op.interaction();
    return Map.of("operationId",op.operationId(),"action",op.operationCode(),"contract",contract.code(),
        "version",contract.version(),"trigger",contract.trigger().name(),"nameZh",op.nameZh(),"nameEn",op.nameEn());
  }

  /** {@inheritDoc} */
  @Override public Map<String,Object> studio(Context c,String type){
    manage(c,type);
    return transaction.call(()->{
    permit(c,type,null,false);
    var link=links.get(type);
    return Map.of("definitions",store.studioFields(c.tenantId(),type),
        "runs",store.studioRuns(c.tenantId(),type),"target",link==null?"":link.target(),
        "mappingKeys",link==null?List.of():link.mappingKeys(),
        "lookupOperation",link==null?"":link.lookupOperation(),
        "prerequisiteOutcomes",link==null?Map.of():link.prerequisiteOutcomes());
    });
  }

  /** {@inheritDoc} */
  @Override public void configureStudio(Context c,String type,Extension input){
    transaction.run(()->{
      manage(c,type);
      permit(c,type,null,true);
      String key=input.fieldKey(),kind=input.fieldType(),label=input.label();
      String tenant=c.tenantId();
      if("_link".equals(key)){
        var link=links.get(type);
        if(link==null||!Set.of("ON","OFF","AUTO").contains(kind))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        if(!"OFF".equals(kind))publicationTarget(c,type);
        // 目标和来源映射由 Provider 固定。触发字段只能选租户已登记且当前可写的日期。
        if("AUTO".equals(kind)){
          if(label==null||!label.matches("ext_[a-z][a-z0-9_]{0,59}"))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
          var fields=store.lockExtension(tenant,type,label);
          if(fields.isEmpty()||!"DATE".equals(fields.getFirst().get("fieldType")))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
          if(platform.extensionProtection(c,type).modes().containsKey(label))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
          label=link.target()+"|"+label;
          if(label.length()>100)fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        }else label=link.target();
        // 原字段保留旧版前缀。只存字段键，禁止保存模板值、车辆身份或客户端指定的来源主键。
        var mapping=input.mapping()==null?Map.<String,String>of():input.mapping();
        if(!mapping.isEmpty()){
          if("OFF".equals(kind)||!link.mappingKeys().containsAll(mapping.keySet()))
            fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
          for(String source:mapping.values()){
            if(source==null||!source.matches("ext_[a-z][a-z0-9_]{0,59}"))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
            var field=store.lockExtension(tenant,type,source);
            if(field.isEmpty()||!"TEXT".equals(field.getFirst().get("fieldType")))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
            if(platform.extensionProtection(c,type).modes().containsKey(source))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
          }
          for(var destination:link.mappingKeys())label+="#"+mapping.getOrDefault(destination,"");
          if(label.length()>100)fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        }
      }else{
        if(key==null||!key.matches("ext_[a-z][a-z0-9_]{0,59}")||label==null||label.isBlank()||
            label.length()>100||label.codePoints().anyMatch(Character::isISOControl)||
            !Set.of("TEXT","NUMBER","DATE").contains(kind)||
            descriptor(type).fields().stream().anyMatch(f->f.key().equalsIgnoreCase(key)))
          fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      }
      var prior=store.lockExtension(tenant,type,key);
      if(input.revision()==-1&&prior.isEmpty()){
        if(store.addExtension(tenant,type,key,kind,label,c.actorId())!=1)fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      }else if(!"_link".equals(key)||input.revision()<0||
          store.changeLink(label,tenant,type,kind,c.actorId(),input.revision())!=1)fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c,type,"STUDIO");
    });
  }

  /** 按同一租户、原单及版本重新读取映射，禁止从受限字段向下游传值，禁止回退到客户端替代值。 */
  private LinkInput mapped(Context c,String type,UUID record,LinkInput input,Object label){
    String[] parts=String.valueOf(label).split("#",-1);
    if(parts.length==1)return input;
    var link=requireTarget(c,type);
    var keys=link.mappingKeys();
    if(parts.length!=keys.size()+1)fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    permit(c,type,record.toString(),false);
    var restricted=platform.extensionProtection(c,type).modes();
    var sources=new LinkedHashMap<String,String>();
    for(int i=1;i<parts.length;i++)if(!parts[i].isEmpty()){
      if(restricted.containsKey(parts[i]))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
      if(store.lockValueRevision(c.tenantId(),type,record.toString(),parts[i])==null)fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      sources.put(keys.get(i-1),parts[i]);
    }
    // 只向业务端口传递选中的字段，缺值时不得回退到客户端输入。
    var mapped=new HashMap<String,String>();
    for(var row:store.extensionValues(c.tenantId(),type,record.toString()))
      sources.forEach((key,source)->{
        if(source.equals(row.get("fieldKey"))&&row.get("fieldValue") instanceof String value)mapped.put(key,value);
      });
    if(mapped.size()!=sources.size())fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    var result=link.mapInput(input,Map.copyOf(mapped),link.options(c,record));
    if(!Objects.equals(result.requestId(),input.requestId()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    return result;
  }

  /** 发布时检查两端管理权和声明关系，办理权在执行时按当前主体校验。 */
  private RecordLink publicationTarget(Context c,String type){
    manage(c,type);
    enabled(type);
    var link=links.get(type);
    if(link==null)throw new Rejection(403,"BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    int split=link.target().lastIndexOf('.');
    String target=link.target().substring(0,split),code=link.target().substring(split+1);
    manage(c,target);
    enabled(target);
    var op=action(target,code);
    verifyPageOperation(c,target,code,op.operationId());
    return link;
  }

  /** 办理和消费均按当前主体重验对象授权，配置发布结果不能充当运行许可。 */
  private RecordLink requireTarget(Context c,String type){
    requireActive(c);
    if(!granted(c.tenantId(),type))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
    enabled(type);
    var link=links.get(type);
    if(link==null)throw new Rejection(403,"BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    int split=link.target().lastIndexOf('.');
    requireCreationOperation(c,link.target().substring(0,split),link.target().substring(split+1));
    return link;
  }

  /** {@inheritDoc} */
  @Override public Map<String,Object> recordOptions(Context c,String type,UUID record){
    return transaction.call(()->{
    var options=requireTarget(c,type).options(c,record);
    permit(c,type,record.toString(),false);
    var protection=platform.extensionProtection(c,type);
    var projected=new ArrayList<Map<String,Object>>();
    for(var row:store.extensionValues(c.tenantId(),type,record.toString())){
      var key=(String)row.get("fieldKey");
      String value=protection.display(key,(String)row.get("fieldValue"));
      if(value==null)continue;
      var safe=new LinkedHashMap<>(row);
      safe.put("fieldValue",value);
      projected.add(safe);
    }
    return Map.of("options",options,"values",projected,"restrictions",protection.modes());
    });
  }

  /** {@inheritDoc} */
  @Override public UUID saveAttribute(Context c,String type,UUID record,Attribute input){
    var link=requireTarget(c,type);
    try{
      return transaction.call(()->{
      permit(c,type,null,true);
      var cfg=store.lockExtension(c.tenantId(),type,"_link");
      var rule=cfg.isEmpty()?Map.<String,Object>of():cfg.getFirst();
      boolean auto="AUTO".equals(rule.get("fieldType"))&&
          (link.target()+"|"+input.fieldKey()).equals(String.valueOf(rule.get("label")).split("#",2)[0]);
      if(auto){
        verifyPageOperation(c,"BusinessObject","runLink","BusinessObject.runLink");
        if(input.arrival()==null||input.arrival().requestId()==null||!link.accepts(input.arrival(),true)||input.linkRevision()==null||input.revision()!=-1||
            input.linkRevision()!=((Number)rule.get("revision")).longValue())
          fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      }else if(input.arrival()!=null||input.linkRevision()!=null)fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      requireTarget(c,type).options(c,record);
      permit(c,type,record.toString(),true);
      String key=input.fieldKey(),value=input.value(),tenant=c.tenantId();
      if(key==null||!key.matches("ext_[a-z][a-z0-9_]{0,59}")||value==null||value.isBlank()||
          value.length()>200||value.codePoints().anyMatch(Character::isISOControl))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      if(platform.extensionProtection(c,type).modes().containsKey(key))fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
      var definition=store.lockExtension(tenant,type,key);
      if(definition.isEmpty())fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      switch(String.valueOf(definition.getFirst().get("fieldType"))){
        case "NUMBER" -> {if(!value.matches("-?[0-9]{1,18}([.][0-9]{1,6})?"))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");}
        case "DATE" -> {try{java.time.LocalDate.parse(value);}catch(java.time.DateTimeException ex){fail(400,"BUSINESS_OBJECT_INPUT_INVALID");}}
        case "TEXT" -> {}
        default -> fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      }
      var exists=store.lockValueRevision(tenant,type,record.toString(),key)!=null;
      if(!exists&&input.revision()==-1)store.addValue(tenant,type,record.toString(),key,value,c.actorId());
      else if(input.revision()<0||store.changeValue(tenant,type,record.toString(),key,value,c.actorId(),input.revision())!=1)
        fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c,type,"ATTRIBUTE");
      if(!auto)return null;
      // 到场业务日按仓储本地时区 Asia/Shanghai 判断，不接受未来日期。日期写入和下游登记共用 REQUIRED 事务，失败不得留下已触发的日期。
      if(!"DATE".equals(definition.getFirst().get("fieldType"))||
          java.time.LocalDate.parse(value).isAfter(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))))
        fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      var task=link.execute(c,record,mapped(c,type,record,input.arrival(),rule.get("label")),eventCallback(c,type,link));
      studioResult(c,type,input,link,"AUTO_SUCCESS");
      return task;
      });
    }catch(RuntimeException error){
      if(input.arrival()!=null&&input.arrival().requestId()!=null&&input.linkRevision()!=null&&input.linkRevision()>=0){
        transaction.run(()->{
          permit(c,type,null,true);
          studioResult(c,type,input,link,error instanceof Rejection?"AUTO_REJECTED":"AUTO_FAILED");
        });
      }
      throw error;
    }
  }

  /** 自动执行只留脱敏摘要，来源字段、车辆信息和失败正文不进入运行日志。 */
  private void studioResult(Context c,String type,Attribute input,RecordLink link,String result){
    store.recordRun(c.tenantId(),type,input.arrival().requestId().toString(),link.target(),input.linkRevision(),result,c.actorId());
  }

  /** {@inheritDoc} */
  @Override public UUID runLink(Context c,String type,UUID record,long revision,LinkInput input){
    var link=requireTarget(c,type);
    if(input==null||input.requestId()==null||!link.accepts(input,false)||revision<0)
      throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
    try{
      return transaction.call(()->{
        permit(c,type,null,true);
        var rows=store.lockExtension(c.tenantId(),type,"_link");
        if(rows.isEmpty()||!"ON".equals(rows.getFirst().get("fieldType"))||
            !link.target().equals(String.valueOf(rows.getFirst().get("label")).split("#",2)[0])||
            ((Number)rows.getFirst().get("revision")).longValue()!=revision)
          fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
        var id=requireTarget(c,type).execute(c,record,mapped(c,type,record,input,rows.getFirst().get("label")),eventCallback(c,type,link));
        store.recordRun(c.tenantId(),type,input.requestId().toString(),link.target(),revision,"SUCCESS",c.actorId());
        return id;
      });
    }catch(RuntimeException failure){
      // 先回滚业务事务再写失败摘要。禁止保存异常原文、车辆标识和字段值。
      transaction.run(()->{permit(c,type,null,true);store.recordRun(c.tenantId(),type,input.requestId().toString(),link.target(),
          revision,failure instanceof Rejection?"REJECTED":"FAILED",c.actorId());});
      throw failure;
    }
  }

  private final Map<String,CreationPort> creations=new TreeMap<>();

  /** 以有向层级限制循环，父级编码不能被任意其他对象或字符串替代。 */
  private boolean compatible(String source,String target){
    if(!creations.containsKey(source)||!creations.containsKey(target))return false;
    var from=creations.get(source).schema();
    var to=creations.get(target).schema();
    return !from.outputs().isEmpty()&&!to.inputs().isEmpty()&&from.level()<to.level()&&
        (to.parent().isEmpty()||source.equals(to.parent()));
  }

  /** {@inheritDoc} */
  @Override public Map<String,Object> creationPlan(Context c,String type){
    return transaction.call(()->{
      manage(c,type);
      permit(c,type,null,false);
      var source=creations.get(type);
      var targets=new ArrayList<Map<String,Object>>();
      for(var entry:creations.entrySet()){
        String target=entry.getKey();
        if(compatible(type,target)&&granted(c.tenantId(),target)&&Boolean.TRUE.equals(store.typeEnabled(target))){
          var d=descriptor(target);
          targets.add(Map.of("type",target,"version",d.version(),"nameZh",d.nameZh(),"nameEn",d.nameEn(),
              "schema",entry.getValue().schema()));
        }
      }
      var history=new ArrayList<Map<String,Object>>();
      for(var row:store.creationHistory(c.tenantId(),type,false)){
        var copy=new LinkedHashMap<>(row);
        copy.put("mapping",codec.facts(row.get("mapping")));
        history.add(copy);
      }
      return Map.of("outputs",source==null?Map.of():source.schema().outputs(),"targets",targets,"history",history);
    });
  }

  /** 持久化映射不信任客户端字段、目标版本或前端校验结果。 */
  private void validateCreation(String source,CreationRule rule){
    if(rule.target()==null||!compatible(source,rule.target())||rule.mapping()==null||rule.mapping().isEmpty()||
        rule.codeSuffix()==null||!rule.codeSuffix().matches("[a-zA-Z0-9._-]{0,16}")||
        rule.nameSuffix()==null||rule.nameSuffix().length()>40||rule.nameSuffix().codePoints().anyMatch(Character::isISOControl))
      fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    if(rule.sourceVersion()!=descriptor(source).version()||rule.targetVersion()!=descriptor(rule.target()).version())
      fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    var outputs=creations.get(source).schema().outputs();
    var to=creations.get(rule.target()).schema();
    if(!rule.mapping().keySet().containsAll(to.required()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    for(var entry:rule.mapping().entrySet()){
      String key=entry.getValue();
      String input=to.inputs().get(entry.getKey());
      String output=key==null?null:outputs.get(key);
      if(input==null||output==null||!(input.equals(output)||"TEXT".equals(input)&&"CODE".equals(output)||
          "PARENT".equals(input)&&"code".equals(key)&&source.equals(to.parent())))
        fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    }
    if("PARENT".equals(to.inputs().get("parentCode"))&&rule.codeSuffix().isEmpty()&&
        to.distinctCode())fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
  }

  /** 从已发布快照重建规则；只处理数据库确定的类型。 */
  private CreationRule rule(Map<String,Object> row){
    return new CreationRule(((Number)row.get("revision")).longValue(),Boolean.TRUE.equals(row.get("enabled"))||
        Integer.valueOf(1).equals(row.get("enabled")), (String)row.get("target"),
        ((Number)row.get("sourceVersion")).intValue(),((Number)row.get("targetVersion")).intValue(),
        codec.facts(row.get("mapping")),(String)row.get("codeSuffix"),(String)row.get("nameSuffix"));
  }

  /** {@inheritDoc} */
  @Override public void publishCreation(Context c,String type,CreationRule input){
    transaction.run(()->{
      manage(c,type);
      permit(c,type,null,true);
      var history=store.creationHistory(c.tenantId(),type,true);
      var old=history.isEmpty()?null:rule(history.getFirst());
      if(input.revision()!=(old==null?-1:old.revision()))fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      if(input.enabled()){
        validateCreation(type,input);
        manage(c,input.target());
        enabled(type);
        enabled(input.target());
        verifyPageOperation(c,type,"create",type+".create");
        verifyPageOperation(c,input.target(),"create",input.target()+".create");
      }else if(old==null||!old.enabled())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      // 目标撤权后仍允许来源配置管理员停用，但不允许随停用修改原映射。
      var body=input.enabled()?input:old;
      var next=new CreationRule(input.revision()+1,input.enabled(),body.target(),body.sourceVersion(),
          body.targetVersion(),body.mapping(),body.codeSuffix(),body.nameSuffix());
      if(store.insertCreation(c.tenantId(),type,c.actorId(),next,write(next.mapping()))!=1)
        fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c,type,next.enabled()?"CREATION_PUBLISH":"CREATION_STOP");
    });
  }

  /** 检查实际执行者的操作与页面准入，配置管理员身份不得替代业务身份。 */
  private void requireCreationOperation(Context c,String type,String code){
    var op=action(type,code);
    if(!granted(c.tenantId(),type)||!platform.operationAllowed(c,op.operationId(),op.permissionCode()))
      fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
    enabled(type);
    verifyPageOperation(c,type,code,op.operationId());
  }

  /** {@inheritDoc} */
  @Override public void afterCreate(Context c,String type,String id,Supplier<Map<String,String>> facts){
    if(!creations.containsKey(type)||creations.get(type).schema().outputs().isEmpty())return;
    var rows=store.liveCreation(c.tenantId(),type,()->platform.active(c));
    if(rows.isEmpty())return;
    var plan=rule(rows.getFirst());
    if(!plan.enabled())return;
    // 回滚只留不可反推业务字段的请求摘要。独立事务重新复核主体，不复用失败事务的写许可。
    transaction.afterRollback(()->store.appendCreationRun(c.tenantId(),type,id,plan.target()+".create",c.actorId(),
        plan.revision(),"CREATE_ROLLBACK",()->platform.active(c)));
    validateCreation(type,plan);
    requireCreationOperation(c,type,"create");
    requireCreationOperation(c,type,"list");
    requireCreationOperation(c,plan.target(),"create");
    var original=facts.get();
    var values=new LinkedHashMap<String,String>();
    for(var binding:plan.mapping().entrySet()){
      String field=binding.getKey(),value=original.get(binding.getValue());
      if(value==null)fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
      if("code".equals(field))value+=plan.codeSuffix();
      if("name".equals(field))value+=plan.nameSuffix();
      values.put(field,value);
    }
    var target=creations.get(plan.target());
    // 先占用真实来源主键作为幂等键；事务提交后日志才对外可见。后续任意一级失败都会回滚整条链。
    store.appendCreationRun(c.tenantId(),type,id,plan.target()+".create",c.actorId(),plan.revision(),
        "CREATE_SUCCESS",()->platform.active(c));
    String created=target.create(c,Map.copyOf(values));
    if(created==null||created.isBlank())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
  }

  /** 普通关联命令没有事件副作用；只有声明了待办执行器的命令才在新增事务中派发。 */
  private java.util.function.Consumer<UUID> eventCallback(Context c,String type,RecordLink link){
    return link instanceof PreparationLink ? id->dispatchPreparation(c,type,id) : id->{};
  }

  /** 仅用真实新增记录标识派发，不在事件中复制来源业务数据。 */
  @Override public void dispatchPreparation(Context c,String type,UUID task){
    var port=preparations.get(type);
    if(port==null)throw new Rejection(403,"BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    var plan=publishedPlan(c,type,port.eventCode());
    if(plan==null||!plan.enabled())return;
    validateBranches(type,plan);
    var facts=eventLink(c,type).preparationFacts(c,task);
    var matched=matchStage(plan,facts,1);
    if(matched.isEmpty())return;
    for(var b:matched)requirePreparation(c,type,b.target());
    String batch=UUID.randomUUID().toString();
    store.startBatch(c.tenantId(),batch,batch,c.actorId(),matched.size());
    enqueueStage(c,type,task.toString(),platform.memberKey(c),0,plan,matched,batch,batch,null);
  }

  /** 按业务提供方声明的原操作复核目标授权，不允许待办配置获得登记凭证的能力。 */
  private void requirePreparation(Context c,String type,String target){
    var link=eventLink(c,type);
    var op=link.preparationTargets().get(target);
    if(op==null)throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
    var declared=preparationOperation(target,op);
    enabled(target);
    if(!granted(c.tenantId(),target)||!platform.operationAllowed(c,declared.operationId(),declared.permissionCode()))
      fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
  }

  /** 后台分支只能指向无页面的业务事件，拒绝把现场命令配置为待办。 */
  private Operation preparationOperation(String target,String code){
    var declared=action(target,code);
    if(declared.interaction().trigger()!=InteractionContract.Trigger.BUSINESS_EVENT
        ||declared.pageOperation()!=null||declared.permissionCode()==null||declared.permissionCode().isBlank())
      fail(403,"BUSINESS_OBJECT_ACCESS_DENIED");
    return declared;
  }

  /** 按受控目录返回待办分支，同一来源记录每类任务最多一条。 */
  private Map<String,Object> preparationPlans(Context c,String type,PreparationLink link){
    var targets=new ArrayList<Map<String,Object>>();
    var input=link.preparationInput();
    for(var key:new TreeSet<>(link.preparationTargets().keySet())){
      if(!granted(c.tenantId(),key)||!Boolean.TRUE.equals(store.typeEnabled(key)))continue;
      var d=descriptor(key);
      var node=preparationOperation(key,link.preparationTargets().get(key));
      targets.add(Map.of("type",key,"version",d.version(),"nameZh",d.nameZh(),"nameEn",d.nameEn(),
        "schema",Map.of("inputs",Map.of(input.input(),input.kind()),"required",List.of(input.input()),"distinctCode",false),
        "defaultMapping",Map.of(input.input(),input.defaultSource()),
        "runtimeOperation",node.operationId(),
        "nodes",List.of(nodeContract(node)),"actions",List.of(node.operationCode())));
    }
    var plans=new ArrayList<Map<String,Object>>();
    var row=store.operationPlan(c.tenantId(),type,link.eventCode());
    if(row!=null&&!row.isEmpty()){
      var item=new LinkedHashMap<>(row);
      item.put("snapshot",codec.operationPlan(row.get("snapshot")));plans.add(item);
    }
    return Map.of("supported",true,"arrival",true,"mode","PREPARATION","maxBranches",Math.min(8,link.preparationTargets().size()),"maxStages",1,"triggers",List.of(link.eventCode()),"outputs",link.preparationFields(),"targets",targets,
        "plans",plans,"runs",visibleActionRuns(c,type));
  }

  /** 待办仅接收一个白名单引用，固定同级并行，不能提交作业 ID、凭证、审批或补偿命令。 */
  private void validatePreparation(String type,OperationPlan plan,PreparationLink link){
    var input=link.preparationInput();
    if(!link.eventCode().equals(plan.trigger())||plan.branches()==null||plan.branches().isEmpty()||
        plan.branches().size()>Math.min(8,link.preparationTargets().size()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    if(plan.sourceVersion()!=descriptor(type).version())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    var targets=new HashSet<String>();var slots=new HashSet<String>();boolean fallback=false;
    for(var b:plan.branches()){
      if(b==null||b.target()==null||!link.preparationTargets().containsKey(b.target())||!targets.add(b.target())||
          b.slot()==null||!b.slot().matches("[a-z][a-z0-9_]{0,31}")||!slots.add(b.slot())||!Objects.equals(link.preparationTargets().get(b.target()),b.action())||
          b.stage()!=1||b.compensate()||!"".equals(b.codeSuffix())||!"".equals(b.nameSuffix())||
          b.mapping()==null||!b.mapping().keySet().equals(Set.of(input.input()))||b.mapping().get(input.input())==null||
          !input.kind().equals(link.preparationFields().get(b.mapping().get(input.input()))))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      if(b.targetVersion()!=descriptor(b.target()).version())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      if("ELSE".equals(b.operator())){if(fallback)fail(400,"BUSINESS_OBJECT_INPUT_INVALID");fallback=true;}
      BranchConditions.validate(link.preparationFields(),b);
    }
  }

  /** 发现、发布与投递共用来源白名单；缺少执行端口或原操作声明时不开放节点。 */
  private List<String> sourceTriggers(String type){
    var events=preparations.get(type);
    if(events!=null)return List.of(events.eventCode());
    var port=creations.get(type);
    if(port==null||port.schema().outputs().isEmpty())return List.of();
    var codes=descriptor(type).operations().stream().map(Operation::operationCode).collect(java.util.stream.Collectors.toSet());
    return port.sourceOperations().stream().filter(codes::contains).distinct().toList();
  }

  /** 只加载单个来源的不可变快照，操作名不能由客户端指向其他领域命令。 */
  private OperationPlan publishedPlan(Context c,String type,String trigger){
    var row=store.livePlan(c.tenantId(),type,trigger,()->platform.active(c));
    if(row==null||row.isEmpty())return null;
    var plan=codec.operationPlan(row.get("snapshot"));
    if(!trigger.equals(plan.trigger()))fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    return plan;
  }

  /** {@inheritDoc} */
  @Override public Map<String,Object> operationPlans(Context c,String type){
    return transaction.call(()->{
      manage(c,type);
      permit(c,type,null,false);
      if(preparations.containsKey(type))return preparationPlans(c,type,preparations.get(type));
      var source=creations.get(type);
      if(sourceTriggers(type).isEmpty())return Map.of("supported",false);
      var targets=new ArrayList<Map<String,Object>>();
      for(var entry:creations.entrySet()){
        String target=entry.getKey();
        var port=entry.getValue();
        if(!compatible(type,target)||targetActions(target).isEmpty()||!granted(c.tenantId(),target)
            ||!Boolean.TRUE.equals(store.typeEnabled(target)))continue;
        var d=descriptor(target);
        targets.add(Map.of("type",target,"version",d.version(),"nameZh",d.nameZh(),"nameEn",d.nameEn(),
            "schema",port.schema(),"updateInputs",port.updateInputs(),"nodes",targetActions(target).stream()
                .map(code->nodeContract(action(target,code))).toList(),"actions",targetActions(target)));
      }
      var plans=new ArrayList<Map<String,Object>>();
      for(var trigger:sourceTriggers(type)){
        var row=store.operationPlan(c.tenantId(),type,trigger);
        if(row!=null&&!row.isEmpty()){
          var copy=new LinkedHashMap<>(row);
          copy.put("snapshot",codec.operationPlan(row.get("snapshot")));
          plans.add(copy);
        }
      }
      var outputs=new LinkedHashMap<>(source.schema().outputs());
      outputs.put("enabled","BOOLEAN");
      return Map.of("supported",true,"mode","STANDARD","maxBranches",8,"maxStages",4,"triggers",sourceTriggers(type),"outputs",outputs,"targets",targets,"plans",plans,
          "runs",visibleActionRuns(c,type));
    });
  }

  /** 显式目标输入白名单。启停只接受来源状态或配置的布尔常量，不从任意字段解析身份。 */
  private void validateBranches(String type,OperationPlan plan){
    if(preparations.containsKey(type)){validatePreparation(type,plan,preparations.get(type));return;}
    if(!sourceTriggers(type).contains(plan.trigger())||!creations.containsKey(type)||creations.get(type).schema().outputs().isEmpty()
        ||plan.branches()==null||plan.branches().isEmpty()||plan.branches().size()>8)
      fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
    if(plan.sourceVersion()!=descriptor(type).version())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    var fields=new HashMap<>(creations.get(type).schema().outputs());
    fields.put("enabled","BOOLEAN");
    var slots=new HashSet<String>();
    var codes=new HashSet<String>();
    var fallback=new HashSet<Integer>();
    var stages=new TreeSet<Integer>();
    for(var branch:plan.branches()){
      if(branch==null||branch.slot()==null||!branch.slot().matches("[a-z][a-z0-9_]{0,31}")||
          !slots.add(branch.slot())||branch.target()==null||!compatible(type,branch.target())||
          !targetActions(branch.target()).contains(branch.action())||branch.mapping()==null)
        fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      if(descriptor(branch.target()).version()!=branch.targetVersion())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      action(branch.target(),branch.action());
      if(branch.stage()<1||branch.stage()>4||branch.compensate()&&
          (!"create".equals(branch.action())||!targetActions(branch.target()).contains("setStatus")))
        fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      stages.add(branch.stage());
      if("ELSE".equals(branch.operator())){
        if(!fallback.add(branch.stage()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      }
      BranchConditions.validate(fields,branch);
      if("create".equals(branch.action())){
        validateCreation(type,new CreationRule(plan.revision(),true,branch.target(),plan.sourceVersion(),
            branch.targetVersion(),branch.mapping(),branch.codeSuffix(),branch.nameSuffix()));
        if(!codes.add(branch.target()+"/"+branch.codeSuffix().toLowerCase(Locale.ROOT)))
          fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      }else{
        if(!"".equals(branch.codeSuffix())||!"".equals(branch.nameSuffix()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        if("setStatus".equals(branch.action())){
          if(!branch.mapping().keySet().equals(Set.of("enabled"))||
              !Set.of("enabled","true","false").contains(branch.mapping().get("enabled")))
            fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
        }else if("update".equals(branch.action())){
          if(branch.mapping().isEmpty())fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
          for(var pair:branch.mapping().entrySet()){
            String target=pair.getKey(),origin=pair.getValue();
            var expected=creations.get(branch.target()).updateInputs().get(target);
            if(expected==null||origin==null||!fields.containsKey(origin)
                ||!(expected.equals(fields.get(origin))||"TEXT".equals(expected)&&"CODE".equals(fields.get(origin))))
              fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
          }
        }else fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      }
    }
    if(stages.size()!=stages.last())fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
  }

  /** {@inheritDoc} */
  @Override public void publishOperations(Context c,String type,OperationPlan input){
    transaction.run(()->{
      manage(c,type);
      permit(c,type,null,true);
      if(input.trigger()==null||!sourceTriggers(type).contains(input.trigger()))fail(400,"BUSINESS_OBJECT_INPUT_INVALID");
      var prior=store.operationPlan(c.tenantId(),type,input.trigger());
      var old=prior==null||prior.isEmpty()?null:codec.operationPlan(prior.get("snapshot"));
      if(input.revision()!=(old==null?-1:old.revision()))fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      if(input.enabled()){
        validateBranches(type,input);
        enabled(type);
        if(preparations.containsKey(type)){
          publicationTarget(c,type);
          var link=preparations.get(type);
          for(var b:input.branches()){
            manage(c,b.target());
            enabled(b.target());
            var code=link.preparationTargets().get(b.target());
            preparationOperation(b.target(),code);
          }
        }else{
        verifyPageOperation(c,type,input.trigger(),type+"."+input.trigger());
        verifyPageOperation(c,type,"list",type+".list");
        for(var b:input.branches()){
          manage(c,b.target());
          enabled(b.target());
          verifyPageOperation(c,b.target(),b.action(),b.target()+"."+b.action());
          verifyPageOperation(c,b.target(),"list",b.target()+".list");
          if(b.compensate())verifyPageOperation(c,b.target(),"setStatus",b.target()+".setStatus");
        }
        }
      }else if(old==null||!old.enabled())fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      var body=input.enabled()?input:old;
      var next=new OperationPlan(input.trigger(),input.revision()+1,input.enabled(),body.sourceVersion(),body.branches());
      if(store.appendOperation(c.tenantId(),type,next.trigger(),next.revision(),write(next),c.actorId())!=1)
        fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      audit(c,type,next.enabled()?"OPERATION_PUBLISH":"OPERATION_STOP");
    });
  }

  /** {@inheritDoc} */
  @Override public void afterOperation(Context c,String type,String operation,String id,long version){
    var source=creations.get(type);
    var parent=transaction.trace();
    if(parent!=null&&parent.undo())return;
    if(source==null||source.schema().outputs().isEmpty()||!sourceTriggers(type).contains(operation))return;
    var plan=publishedPlan(c,type,operation);
    if(plan==null||!plan.enabled())return;
    validateBranches(type,plan);
    requireCreationOperation(c,type,operation);
    requireCreationOperation(c,type,"list");
    var facts=source.inspect(c,id);
    if(facts.version()!=version)fail(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
    var member=platform.memberKey(c);
    var matched=matchStage(plan,facts.fields(),1);
    if(matched.isEmpty())return;
    String batch=UUID.randomUUID().toString(),trace=parent==null?batch:parent.trace();
    store.startBatch(c.tenantId(),batch,trace,c.actorId(),matched.size());
    enqueueStage(c,type,id,member,version,plan,matched,trace,batch,parent==null?null:parent.event());
  }

  /** 默认分支只在同一级普通条件均不成立时参与。 */
  private List<Branch> matchStage(OperationPlan plan,Map<String,String> facts,int stage){
    return BranchConditions.match(plan.branches().stream().filter(b->b.stage()==stage).toList(),facts);
  }

  private void enqueueStage(Context c,String type,String id,String member,long version,OperationPlan plan,
      List<Branch> matched,String trace,String batch,String parent){
    for(var b:matched)store.enqueueAction(c.tenantId(),new ConfigurationStore.Job(c.actorId(),member,type,
        plan.trigger(),id,version,plan.revision(),b.slot(),b.target(),b.action(),trace,batch,parent,b.stage(),b.compensate()));
  }

  /** 与链路详情执行相同的租户目标过滤，撤销目录授权后不再返回该目标的执行记录。 */
  private List<Map<String,Object>> visibleActionRuns(Context c,String type){
    var allowed=new HashMap<String,Boolean>();
    return store.actionRuns(c.tenantId(),type).stream()
        .filter(row->row.get("targetType") instanceof String target
            &&allowed.computeIfAbsent(target,key->granted(c.tenantId(),key))).toList();
  }

  /** 已授权元数据追踪。拒绝用其他对象的链路标识跨租户或跨目录穿透。 */
  @Override public List<Map<String,Object>> traceOperations(Context c,String type,UUID trace){
    return transaction.call(()->{
      manage(c,type);
      permit(c,type,null,false);
      var allowed=new HashMap<String,Boolean>();
      var rows=store.traceRows(c.tenantId(),type,trace.toString()).stream()
          .filter(r->allowed.computeIfAbsent((String)r.get("sourceType"),k->granted(c.tenantId(),k))
              &&allowed.computeIfAbsent((String)r.get("targetType"),k->granted(c.tenantId(),k))).toList();
      var lookedUp=new HashSet<List<String>>();
      for(var row:rows){
        // 来源主键仅供内部关联，任何路径均先移除，不能作为浏览器可枚举的记录入口。
        var source=(String)row.remove("internalSource");
        var owner=(String)row.get("sourceType");
        var link=preparations.get(owner);
        if(source==null||link==null||!link.eventCode().equals(row.get("sourceOp"))
            ||!lookedUp.add(List.of(owner,source)))continue;
        var requirements=link.evidencePermissions();
        if(requirements.isEmpty()||requirements.stream().anyMatch(key->
            !platform.operationAllowed(c,"BusinessObject.traceOperations",key)))continue;
        var visible=new HashSet<String>();
        for(var target:link.preparationTargets().keySet())if(allowed.computeIfAbsent(target,k->granted(c.tenantId(),k)))visible.add(target);
        String linked=link.target().substring(0,link.target().lastIndexOf('.'));
        if(!allowed.computeIfAbsent(linked,k->granted(c.tenantId(),k)))continue;
        visible.add(linked);
        var refs=link.evidence(c,UUID.fromString(source),Set.copyOf(visible));
        if(refs==null)continue;
        var receipts=new ArrayList<Map<String,Object>>();
        if(refs.workflowState()!=null)receipts.add(Map.of("service","WORKFLOW","state",refs.workflowState()));
        if(refs.printSource()!=null&&platform.operationAllowed(c,"BusinessObject.traceOperations","print.job:read")){
          var port=printing.get();
          if(port!=null)for(var item:port.history(new com.appnexus.contracts.printing.PrintContext(
              c.tenantId(),c.actorId(),c.requestId()),refs.printSource())){
            // 打印层只返回本人的来源作业；不返回快照、单据标识和设备详情。
            receipts.add(Map.of("service","PRINT","state",Objects.toString(item.get("deliveryState"),
                Objects.toString(item.get("state"),"UNKNOWN"))));
          }
        }
        if(refs.eventSubject()!=null&&refs.eventType()!=null){
          String subject=refs.eventSubject().toString();
          for(var item:store.deliveryReceipts(c.tenantId(),owner,trace.toString(),source,refs.eventType().name(),subject,
              ()->platform.tenantAdministrator(c)&&granted(c.tenantId(),owner))){
            var summary=new LinkedHashMap<>(item);
            summary.put("service","EVENT");
            receipts.add(summary);
          }
        }
        row.put("receipts",List.copyOf(receipts));
      }
      return rows;
    });
  }

  /** 只有永久拒绝或重试耗尽才进入失败汇聚，未迁移的旧任务仍按旧版手动处理。 */
  @Override public void abandonOperation(UUID tenant,UUID job,UUID event){
    var key=new ConfigurationStore.DeliveryKey(tenant.toString(),job.toString(),event.toString());
    var row=store.lockAction(key);
    if(row==null||row.isEmpty())throw new SecurityException();
    if(row.get("batchId")!=null&&"QUEUED".equals(row.get("resultCode")))
      finish(key,row,"FAILED",null,null,null,null);
  }

  /** 节点写入、计数扣减、后继入队与消费回执同事务。禁止在等待其他目标期间占用工作线程。 */
  private void finish(ConfigurationStore.DeliveryKey key,Map<String,Object> row,String result,String target,
      Long version,OperationPlan plan,Map<String,String> facts){
    store.completeAction(key,result,target,version);
    String batch=(String)row.get("batchId");
    if(batch==null)return;
    int stage=((Number)row.get("stageNo")).intValue();
    boolean success="SUCCESS".equals(result)||"COMPENSATED".equals(result);
    var join=store.arrive(key,batch,stage,!success);
    if(((Number)join.get("remaining")).intValue()!=0)return;
    boolean failed=((Number)join.get("failed")).intValue()>0;
    if(stage==0){
      store.advance(key,batch,0,0,failed?"REVIEW":"COMPENSATED");
      return;
    }
    String trace=(String)row.get("traceId"),type=(String)row.get("sourceType"),member=(String)row.get("member");
    String id=(String)row.get("sourceId"),actor=(String)row.get("actor");
    long basis=((Number)row.get("sourceVersion")).longValue();
    if(failed){
      var candidates=store.undoCandidates(key,batch);
      if(candidates.isEmpty()){store.advance(key,batch,stage,0,"FAILED");return;}
      store.advance(key,batch,0,candidates.size(),"COMPENSATING");
      int index=0;
      for(var candidate:candidates){
        store.enqueueAction(key.tenant(),new ConfigurationStore.Job(actor,member,type,(String)row.get("sourceOp"),
            id,basis,((Number)row.get("revision")).longValue(),"~undo"+(++index),(String)candidate.get("targetType"),
            "undoCreate",trace,batch,(String)candidate.get("originalEvent"),0,false));
      }
      return;
    }
    var next=matchStage(Objects.requireNonNull(plan),Objects.requireNonNull(facts),stage+1);
    if(next.isEmpty()){store.advance(key,batch,stage,0,"DONE");return;}
    store.advance(key,batch,stage+1,next.size(),"RUNNING");
    enqueueStage(new Context(key.tenant(),actor,key.event()),type,id,member,basis,plan,next,trace,batch,(String)row.get("parentEvent"));
  }

  /** 仅停用本批次显式标记且版本未变化的新建记录。由目标原用例阻止删除、越权或破坏父子约束。 */
  private void undo(ConfigurationStore.DeliveryKey key,Map<String,Object> row,Context c,OperationPlan plan){
    var original=store.originalAction(key);
    String type=(String)row.get("targetType");
    if(original==null||plan.branches().stream().noneMatch(b->b.compensate()&&"create".equals(b.action())&&
        b.slot().equals(original.get("branchKey"))&&type.equals(b.target())))throw new SecurityException();
    requireCreationOperation(c,type,"list");
    requireCreationOperation(c,type,"setStatus");
    String id=(String)original.get("targetId");
    long basis=((Number)original.get("targetVersion")).longValue();
    var port=creations.get(type);
    if(port.inspect(c,id).version()!=basis){
      finish(key,row,"UNDO_CONFLICT",null,null,null,null);return;
    }
    long updated=port.apply(c,"setStatus",id,basis,Map.of("enabled","false"));
    finish(key,row,"COMPENSATED",id,updated,null,null);
  }

  /** {@inheritDoc} */
  @Override public void deliverOperation(UUID tenant,UUID job,UUID event){
    var key=new ConfigurationStore.DeliveryKey(tenant.toString(),job.toString(),event.toString());
    var row=store.lockAction(key);
    if(row==null||row.isEmpty())throw new SecurityException();
    // 已计入终态的失败任务不能通过事件中心重放重新打开批次，避免补偿之后再次建单。
    if("FAILED".equals(row.get("resultCode")))throw new SecurityException("ACTION_BATCH_CLOSED");
    if(!"QUEUED".equals(row.get("resultCode")))return;
    var trace=new ConfigurationTransaction.Trace(Objects.toString(row.get("traceId"),key.event()),key.event(),
        "undoCreate".equals(row.get("targetOp")));
    transaction.traced(trace,()->{deliverLocked(key,row);return null;});
  }

  private void deliverLocked(ConfigurationStore.DeliveryKey key,Map<String,Object> row){
    String type=(String)row.get("sourceType"),trigger=(String)row.get("sourceOp"),id=(String)row.get("sourceId");
    var c=new Context(key.tenant(),(String)row.get("actor"),key.event());
    if(!platform.active(c)||!platform.memberKey(c).equals(row.get("member")))throw new SecurityException();
    var plan=publishedPlan(c,type,trigger);
    if(plan==null||!plan.enabled()||plan.revision()!=((Number)row.get("revision")).longValue()){
      finish(key,row,"PLAN_CHANGED",null,null,null,null);return;
    }
    validateBranches(type,plan);
    if(preparations.containsKey(type)&&preparations.get(type).eventCode().equals(trigger)){
      var link=eventLink(c,type);
      var task=UUID.fromString(id);
      var values=link.preparationFacts(c,task);
      var selected=matchStage(plan,values,1).stream().filter(b->b.slot().equals(row.get("branchKey"))&&
          b.target().equals(row.get("targetType"))&&b.action().equals(row.get("targetOp"))).findFirst().orElseThrow(SecurityException::new);
      requirePreparation(c,type,selected.target());
      var value=values.get(selected.mapping().get(link.preparationInput().input()));
      if(value==null||value.isBlank())throw new Rejection(409,"BUSINESS_OBJECT_VERSION_CONFLICT");
      link.prepare(c,task,UUID.fromString(key.id()),selected.target(),value);
      finish(key,row,"SUCCESS",key.id(),0L,plan,values);return;
    }
    requireCreationOperation(c,type,trigger);
    requireCreationOperation(c,type,"list");
    var facts=creations.get(type).inspect(c,id);
    if(facts.version()!=((Number)row.get("sourceVersion")).longValue()){
      finish(key,row,"SOURCE_CHANGED",null,null,null,null);return;
    }
    if("undoCreate".equals(row.get("targetOp"))){undo(key,row,c,plan);return;}
    var branch=matchStage(plan,facts.fields(),((Number)row.get("stageNo")).intValue()).stream()
        .filter(b->b.slot().equals(row.get("branchKey"))&&b.target().equals(row.get("targetType"))&&b.action().equals(row.get("targetOp")))
        .findFirst().orElseThrow(SecurityException::new);
    requireCreationOperation(c,branch.target(),branch.action());
    requireCreationOperation(c,branch.target(),"list");
    var values=new LinkedHashMap<String,String>();
    for(var pair:branch.mapping().entrySet()){
      String from=pair.getValue();
      String value=Set.of("true","false").contains(from)?from:facts.fields().get(from);
      if(value==null)throw new SecurityException();
      if("code".equals(pair.getKey()))value+=branch.codeSuffix();
      if("name".equals(pair.getKey()))value+=branch.nameSuffix();
      values.put(pair.getKey(),value);
    }
    var previous=store.previousAction(key);
    var port=creations.get(branch.target());
    String target;
    long next;
    if("create".equals(branch.action())){
      if(previous!=null&&!previous.isEmpty()){finish(key,row,"ALREADY_LINKED",null,null,null,null);return;}
      target=port.create(c,Map.copyOf(values));
      next=port.inspect(c,target).version();
    }else{
      if(previous==null||previous.isEmpty()){finish(key,row,"NO_LINK",null,null,null,null);return;}
      target=(String)previous.get("targetId");
      long basis=((Number)previous.get("targetVersion")).longValue();
      if(((Number)previous.get("sourceVersion")).longValue()>=facts.version()||port.inspect(c,target).version()!=basis){
        finish(key,row,"TARGET_CHANGED",null,null,null,null);return;
      }
      next=port.apply(c,branch.action(),target,basis,Map.copyOf(values));
    }
    finish(key,row,"SUCCESS",target,next,plan,facts.fields());
  }
}
