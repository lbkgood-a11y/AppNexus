package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.BusinessObjectManagement.*;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;

/**
 * 并行操作编排、预备事件调度、可靠投递消费、批次汇聚补偿与链路追踪用例服务。
 * <p>消费 {@link OrchestrationPersistencePort} 强类型快照，消除对裸 {@code Map} 字段名与类型强转的散落依赖。
 */
final class ParallelOperationPlanService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final TenantBindingService bindings;
  private final ExtensionStudioService studio;
  private final RecordLinkService links;
  private final CreationPlanService creations;
  private final CatalogGovernancePort governanceStore;
  private final OrchestrationPersistencePort store;
  private final ConfigurationTransaction transaction;
  private final ConfigurationCodec codec;
  private final BusinessObjectPlatform platform;

  ParallelOperationPlanService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      TenantBindingService bindings, ExtensionStudioService studio, RecordLinkService links,
      CreationPlanService creations, CatalogGovernancePort governanceStore, OrchestrationPersistencePort store,
      ConfigurationTransaction transaction, ConfigurationCodec codec, BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.governance = governance;
    this.bindings = bindings;
    this.studio = studio;
    this.links = links;
    this.creations = creations;
    this.governanceStore = governanceStore;
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
  }

  /** 统一操作元数据来自原 Provider，节点发现不产生运行许可。 */
  private Map<String, Object> nodeContract(Operation op) {
    var contract = op.interaction();
    return Map.of("operationId", op.operationId(), "action", op.operationCode(), "contract", contract.code(),
        "version", contract.version(), "trigger", contract.trigger().name(),
        "nameZh", op.nameZh(), "nameEn", op.nameEn());
  }

  /** 发现、发布与投递共用来源白名单；缺少执行端口或原操作声明时不开放节点。 */
  List<String> sourceTriggers(String type) {
    var events = catalog.preparations.get(type);
    if (events != null) return List.of(events.eventCode());
    var port = catalog.creations.get(type);
    if (port == null || port.schema().outputs().isEmpty()) return List.of();
    var codes = catalog.descriptor(type).operations().stream().map(Operation::operationCode)
        .collect(java.util.stream.Collectors.toSet());
    return port.sourceOperations().stream().filter(codes::contains).distinct().toList();
  }

  /** 在来源事件提交后派发异步预备任务批次。 */
  void dispatchPreparation(Context c, String type, UUID task) {
    var port = catalog.preparations.get(type);
    if (port == null) throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    var plan = publishedPlan(c, type, port.eventCode());
    if (plan == null || !plan.enabled()) return;
    validateBranches(type, plan);
    var facts = links.eventLink(c, type).preparationFacts(c, task);
    var matched = matchStage(plan, facts, 1);
    if (matched.isEmpty()) return;
    for (var b : matched) requirePreparation(c, type, b.target());
    String batch = UUID.randomUUID().toString();
    store.startBatch(c.tenantId(), batch, batch, c.actorId(), matched.size());
    enqueueStage(c, type, task.toString(), platform.memberKey(c), 0, plan, matched, batch, batch, null);
  }

  private void requirePreparation(Context c, String type, String target) {
    var link = links.eventLink(c, type);
    var op = link.preparationTargets().get(target);
    if (op == null) throw new Rejection(400, "BUSINESS_OBJECT_INPUT_INVALID");
    var declared = preparationOperation(target, op);
    catalog.enabled(target);
    if (!catalog.granted(c.tenantId(), target)
        || !platform.operationAllowed(c, declared.operationId(), declared.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
  }

  private Operation preparationOperation(String target, String code) {
    var declared = catalog.action(target, code);
    if (declared.interaction().trigger() != InteractionContract.Trigger.BUSINESS_EVENT
        || declared.pageOperation() != null || declared.permissionCode() == null || declared.permissionCode().isBlank())
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    return declared;
  }

  private Map<String, Object> preparationPlans(Context c, String type, PreparationLink link) {
    var targets = new ArrayList<Map<String, Object>>();
    var input = link.preparationInput();
    for (var key : new TreeSet<>(link.preparationTargets().keySet())) {
      if (!catalog.granted(c.tenantId(), key) || !Boolean.TRUE.equals(governanceStore.typeEnabled(key))) continue;
      var d = catalog.descriptor(key);
      var node = preparationOperation(key, link.preparationTargets().get(key));
      targets.add(Map.of("type", key, "version", d.version(), "nameZh", d.nameZh(), "nameEn", d.nameEn(),
          "schema", Map.of("inputs", Map.of(input.input(), input.kind()), "required", List.of(input.input()), "distinctCode", false),
          "defaultMapping", Map.of(input.input(), input.defaultSource()),
          "runtimeOperation", node.operationId(),
          "nodes", List.of(nodeContract(node)), "actions", List.of(node.operationCode())));
    }
    var plans = new ArrayList<Map<String, Object>>();
    var row = store.operationPlan(c.tenantId(), type, link.eventCode());
    if (row != null && !row.isEmpty()) {
      var item = new LinkedHashMap<>(row);
      item.put("snapshot", codec.operationPlan(row.get("snapshot")));
      plans.add(item);
    }
    return Map.of("supported", true, "arrival", true, "mode", "PREPARATION",
        "maxBranches", Math.min(8, link.preparationTargets().size()), "maxStages", 1,
        "triggers", List.of(link.eventCode()), "outputs", link.preparationFields(),
        "targets", targets, "plans", plans, "runs", visibleActionRuns(c, type));
  }

  private void validatePreparation(String type, OperationPlan plan, PreparationLink link) {
    var input = link.preparationInput();
    if (!link.eventCode().equals(plan.trigger()) || plan.branches() == null || plan.branches().isEmpty()
        || plan.branches().size() > Math.min(8, link.preparationTargets().size()))
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    if (plan.sourceVersion() != catalog.descriptor(type).version()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    var targets = new HashSet<String>();
    var slots = new HashSet<String>();
    boolean fallback = false;
    for (var b : plan.branches()) {
      if (b == null || b.target() == null || !link.preparationTargets().containsKey(b.target())
          || !targets.add(b.target()) || b.slot() == null || !b.slot().matches("[a-z][a-z0-9_]{0,31}")
          || !slots.add(b.slot()) || !Objects.equals(link.preparationTargets().get(b.target()), b.action())
          || b.stage() != 1 || b.compensate() || !"".equals(b.codeSuffix()) || !"".equals(b.nameSuffix())
          || b.mapping() == null || !b.mapping().keySet().equals(Set.of(input.input()))
          || b.mapping().get(input.input()) == null
          || !input.kind().equals(link.preparationFields().get(b.mapping().get(input.input()))))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      if (b.targetVersion() != catalog.descriptor(b.target()).version()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      if ("ELSE".equals(b.operator())) {
        if (fallback) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        fallback = true;
      }
      BranchConditions.validate(link.preparationFields(), b);
    }
  }

  private OperationPlan publishedPlan(Context c, String type, String trigger) {
    var row = store.livePlan(c.tenantId(), type, trigger, () -> platform.active(c));
    if (row == null || row.isEmpty()) return null;
    var plan = codec.operationPlan(row.get("snapshot"));
    if (!trigger.equals(plan.trigger())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    return plan;
  }

  /** 读取并行操作编排目录、兼容目标、已发布方案与可见分支运行记录。 */
  Map<String, Object> operationPlans(Context c, String type) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      studio.permitConfiguration(c, type, null, false);
      if (catalog.preparations.containsKey(type)) return preparationPlans(c, type, catalog.preparations.get(type));
      var source = catalog.creations.get(type);
      if (sourceTriggers(type).isEmpty()) return Map.of("supported", false);
      var targets = new ArrayList<Map<String, Object>>();
      for (var entry : catalog.creations.entrySet()) {
        String target = entry.getKey();
        var port = entry.getValue();
        var actions = creations.targetActions(target);
        if (!creations.compatible(type, target) || actions.isEmpty() || !catalog.granted(c.tenantId(), target)
            || !Boolean.TRUE.equals(governanceStore.typeEnabled(target))) continue;
        var d = catalog.descriptor(target);
        targets.add(Map.of("type", target, "version", d.version(), "nameZh", d.nameZh(), "nameEn", d.nameEn(),
            "schema", port.schema(), "updateInputs", port.updateInputs(),
            "nodes", actions.stream().map(code -> nodeContract(catalog.action(target, code))).toList(),
            "actions", actions));
      }
      var plans = new ArrayList<Map<String, Object>>();
      for (var trigger : sourceTriggers(type)) {
        var row = store.operationPlan(c.tenantId(), type, trigger);
        if (row != null && !row.isEmpty()) {
          var copy = new LinkedHashMap<>(row);
          copy.put("snapshot", codec.operationPlan(row.get("snapshot")));
          plans.add(copy);
        }
      }
      var outputs = new LinkedHashMap<>(source.schema().outputs());
      outputs.put("enabled", "BOOLEAN");
      return Map.of("supported", true, "mode", "STANDARD", "maxBranches", 8, "maxStages", 4,
          "triggers", sourceTriggers(type), "outputs", outputs, "targets", targets, "plans", plans,
          "runs", visibleActionRuns(c, type));
    });
  }

  private void validateBranches(String type, OperationPlan plan) {
    if (catalog.preparations.containsKey(type)) {
      validatePreparation(type, plan, catalog.preparations.get(type));
      return;
    }
    if (!sourceTriggers(type).contains(plan.trigger()) || !catalog.creations.containsKey(type)
        || catalog.creations.get(type).schema().outputs().isEmpty()
        || plan.branches() == null || plan.branches().isEmpty() || plan.branches().size() > 8)
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    if (plan.sourceVersion() != catalog.descriptor(type).version()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    var fields = new HashMap<>(catalog.creations.get(type).schema().outputs());
    fields.put("enabled", "BOOLEAN");
    var slots = new HashSet<String>();
    var codes = new HashSet<String>();
    var fallback = new HashSet<Integer>();
    var stages = new TreeSet<Integer>();
    for (var branch : plan.branches()) {
      if (branch == null || branch.slot() == null || !branch.slot().matches("[a-z][a-z0-9_]{0,31}")
          || !slots.add(branch.slot()) || branch.target() == null || !creations.compatible(type, branch.target())
          || !creations.targetActions(branch.target()).contains(branch.action()) || branch.mapping() == null)
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      if (catalog.descriptor(branch.target()).version() != branch.targetVersion())
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.action(branch.target(), branch.action());
      var targetAction = TargetAction.find(branch.action()).orElse(null);
      if (targetAction == null || branch.stage() < 1 || branch.stage() > 4 || (branch.compensate()
          && (targetAction != TargetAction.CREATE
              || !creations.targetActions(branch.target()).contains(TargetAction.SET_STATUS.code()))))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      stages.add(branch.stage());
      if ("ELSE".equals(branch.operator()) && !fallback.add(branch.stage()))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      BranchConditions.validate(fields, branch);
      switch (targetAction) {
        case CREATE -> {
          creations.validateCreation(type, new CreationRule(plan.revision(), true, branch.target(), plan.sourceVersion(),
              branch.targetVersion(), branch.mapping(), branch.codeSuffix(), branch.nameSuffix()));
          if (!codes.add(branch.target() + "/" + branch.codeSuffix().toLowerCase(Locale.ROOT)))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
        case SET_STATUS -> {
          if (!"".equals(branch.codeSuffix()) || !"".equals(branch.nameSuffix())
              || !branch.mapping().keySet().equals(Set.of("enabled"))
              || !Set.of("enabled", "true", "false").contains(branch.mapping().get("enabled")))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
        case UPDATE -> {
          if (!"".equals(branch.codeSuffix()) || !"".equals(branch.nameSuffix()) || branch.mapping().isEmpty())
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          for (var pair : branch.mapping().entrySet()) {
            String target = pair.getKey(), origin = pair.getValue();
            var expected = catalog.creations.get(branch.target()).updateInputs().get(target);
            if (expected == null || origin == null || !fields.containsKey(origin)
                || !(expected.equals(fields.get(origin)) || ("TEXT".equals(expected) && "CODE".equals(fields.get(origin)))))
              fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          }
        }
      }
    }
    if (stages.size() != stages.last()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
  }

  /** 发布或停用并行操作编排计划。 */
  void publishOperations(Context c, String type, OperationPlan input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      studio.permitConfiguration(c, type, null, true);
      if (input.trigger() == null || !sourceTriggers(type).contains(input.trigger()))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      var prior = store.operationPlan(c.tenantId(), type, input.trigger());
      var old = prior == null || prior.isEmpty() ? null : codec.operationPlan(prior.get("snapshot"));
      if (input.revision() != (old == null ? -1 : old.revision())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      if (input.enabled()) {
        validateBranches(type, input);
        catalog.enabled(type);
        if (catalog.preparations.containsKey(type)) {
          links.publicationTarget(c, type);
          var link = catalog.preparations.get(type);
          for (var b : input.branches()) {
            catalog.requireReference(c, b.target());
            catalog.enabled(b.target());
            preparationOperation(b.target(), link.preparationTargets().get(b.target()));
          }
        } else {
          governance.verifyPageOperation(c, type, input.trigger(), type + "." + input.trigger());
          governance.verifyPageOperation(c, type, "list", type + ".list");
          for (var b : input.branches()) {
            catalog.requireReference(c, b.target());
            catalog.enabled(b.target());
            governance.verifyPageOperation(c, b.target(), b.action(), b.target() + "." + b.action());
            governance.verifyPageOperation(c, b.target(), "list", b.target() + ".list");
            if (b.compensate()) governance.verifyPageOperation(c, b.target(), TargetAction.SET_STATUS.code(),
                b.target() + "." + TargetAction.SET_STATUS.code());
          }
        }
      } else if (old == null || !old.enabled()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      var body = input.enabled() ? input : old;
      var next = new OperationPlan(input.trigger(), input.revision() + 1, input.enabled(), body.sourceVersion(),
          body.branches());
      if (store.appendOperation(c.tenantId(), type, next.trigger(), next.revision(), codec.encode(next), c.actorId()) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, next.enabled() ? "OPERATION_PUBLISH" : "OPERATION_STOP");
    });
  }

  /** 在来源业务操作事务提交前入队第一阶段匹配分支。 */
  void afterOperation(Context c, String type, String operation, String id, long version) {
    var source = catalog.creations.get(type);
    var parent = transaction.trace();
    if (parent != null && parent.undo()) return;
    if (source == null || source.schema().outputs().isEmpty() || !sourceTriggers(type).contains(operation)) return;
    var plan = publishedPlan(c, type, operation);
    if (plan == null || !plan.enabled()) return;
    validateBranches(type, plan);
    links.requireOperation(c, type, operation);
    links.requireOperation(c, type, "list");
    var facts = source.inspect(c, id);
    if (facts.version() != version) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    var member = platform.memberKey(c);
    var matched = matchStage(plan, facts.fields(), 1);
    if (matched.isEmpty()) return;
    String batch = UUID.randomUUID().toString(), trace = parent == null ? batch : parent.trace();
    store.startBatch(c.tenantId(), batch, trace, c.actorId(), matched.size());
    enqueueStage(c, type, id, member, version, plan, matched, trace, batch, parent == null ? null : parent.event());
  }

  private List<Branch> matchStage(OperationPlan plan, Map<String, String> facts, int stage) {
    return BranchConditions.match(plan.branches().stream().filter(b -> b.stage() == stage).toList(), facts);
  }

  private void enqueueStage(Context c, String type, String id, String member, long version, OperationPlan plan,
      List<Branch> matched, String trace, String batch, String parent) {
    for (var b : matched) store.enqueueAction(c.tenantId(), new OrchestrationPersistencePort.Job(
        c.actorId(), member, type, plan.trigger(), id, version, plan.revision(), b.slot(), b.target(), b.action(),
        trace, batch, parent, b.stage(), b.compensate()));
  }

  private List<Map<String, Object>> visibleActionRuns(Context c, String type) {
    var allowed = new HashMap<String, Boolean>();
    return store.actionRuns(c.tenantId(), type).stream()
        .filter(row -> row.get("targetType") instanceof String target
            && allowed.computeIfAbsent(target, key -> catalog.granted(c.tenantId(), key)))
        .toList();
  }

  /** 读取单条编排追踪链及已授权关联的审批、打印、事件回执摘要。 */
  List<Map<String, Object>> traceOperations(Context c, String type, UUID trace) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      studio.permitConfiguration(c, type, null, false);
      var allowed = new HashMap<String, Boolean>();
      var rows = store.traceRows(c.tenantId(), type, trace.toString()).stream()
          .filter(r -> allowed.computeIfAbsent((String) r.get("sourceType"), k -> catalog.granted(c.tenantId(), k))
              && allowed.computeIfAbsent((String) r.get("targetType"), k -> catalog.granted(c.tenantId(), k)))
          .toList();
      var lookedUp = new HashSet<List<String>>();
      for (var row : rows) {
        // 来源主键仅供内部关联，任何路径均先移除，不能作为浏览器可枚举的记录入口。
        var source = (String) row.remove("internalSource");
        var owner = (String) row.get("sourceType");
        var link = catalog.preparations.get(owner);
        if (source == null || link == null || !link.eventCode().equals(row.get("sourceOp"))
            || !lookedUp.add(List.of(owner, source))) continue;
        var requirements = link.evidencePermissions();
        if (requirements.isEmpty() || requirements.stream().anyMatch(key ->
            !platform.operationAllowed(c, "BusinessObject.traceOperations", key))) continue;
        var visible = new HashSet<String>();
        for (var target : link.preparationTargets().keySet())
          if (allowed.computeIfAbsent(target, k -> catalog.granted(c.tenantId(), k))) visible.add(target);
        String linked = link.target().substring(0, link.target().lastIndexOf('.'));
        if (!allowed.computeIfAbsent(linked, k -> catalog.granted(c.tenantId(), k))) continue;
        visible.add(linked);
        var refs = link.evidence(c, UUID.fromString(source), Set.copyOf(visible));
        if (refs == null) continue;
        var receipts = new ArrayList<Map<String, Object>>();
        if (refs.workflowState() != null) receipts.add(Map.of("service", "WORKFLOW", "state", refs.workflowState()));
        if (refs.printSource() != null && platform.operationAllowed(c, "BusinessObject.traceOperations", "print.job:read")) {
          var port = bindings.printingSupplier().get();
          if (port != null) for (var item : port.history(new com.appnexus.contracts.printing.PrintContext(
              c.tenantId(), c.actorId(), c.requestId()), refs.printSource())) {
            receipts.add(Map.of("service", "PRINT", "state", Objects.toString(item.get("deliveryState"),
                Objects.toString(item.get("state"), "UNKNOWN"))));
          }
        }
        if (refs.eventSubject() != null && refs.eventType() != null) {
          String subject = refs.eventSubject().toString();
          for (var item : store.deliveryReceipts(c.tenantId(), owner, trace.toString(), source, refs.eventType().name(),
              subject, () -> platform.tenantAdministrator(c) && catalog.granted(c.tenantId(), owner))) {
            var summary = new LinkedHashMap<>(item);
            summary.put("service", "EVENT");
            receipts.add(summary);
          }
        }
        row.put("receipts", List.copyOf(receipts));
      }
      return rows;
    });
  }

  /** 重试耗尽后关闭挂起分支并触发批次失败汇聚。 */
  void abandonOperation(UUID tenant, UUID job, UUID event) {
    var key = new OrchestrationPersistencePort.DeliveryKey(tenant.toString(), job.toString(), event.toString());
    var row = OrchestrationPersistencePort.LockedActionSnapshot.of(store.lockAction(key)).orElseThrow(SecurityException::new);
    if (row.batchId() != null && "QUEUED".equals(row.resultCode()))
      finish(key, row, "FAILED", null, null, null, null);
  }

  private void finish(OrchestrationPersistencePort.DeliveryKey key, OrchestrationPersistencePort.LockedActionSnapshot row,
      String result, String target, Long version, OperationPlan plan, Map<String, String> facts) {
    store.completeAction(key, result, target, version);
    if (row.batchId() == null) return;
    boolean success = "SUCCESS".equals(result) || "COMPENSATED".equals(result);
    var join = OrchestrationPersistencePort.BatchJoinSnapshot.fromRow(store.arrive(key, row.batchId(), row.stageNo(), !success));
    if (join.remaining() != 0) return;
    boolean failed = join.failed() > 0;
    if (row.stageNo() == 0) {
      store.advance(key, row.batchId(), 0, 0, failed ? "REVIEW" : "COMPENSATED");
      return;
    }
    if (failed) {
      var candidates = OrchestrationPersistencePort.UndoCandidateSnapshot.listOf(store.undoCandidates(key, row.batchId()));
      if (candidates.isEmpty()) { store.advance(key, row.batchId(), row.stageNo(), 0, "FAILED"); return; }
      store.advance(key, row.batchId(), 0, candidates.size(), "COMPENSATING");
      int index = 0;
      for (var candidate : candidates) {
        store.enqueueAction(key.tenant(), new OrchestrationPersistencePort.Job(
            row.actor(), row.member(), row.sourceType(), row.sourceOp(), row.sourceId(), row.sourceVersion(),
            row.revision(), "~undo" + (++index), candidate.targetType(), "undoCreate", row.traceId(),
            row.batchId(), candidate.originalEvent(), 0, false));
      }
      return;
    }
    var next = matchStage(Objects.requireNonNull(plan), Objects.requireNonNull(facts), row.stageNo() + 1);
    if (next.isEmpty()) { store.advance(key, row.batchId(), row.stageNo(), 0, "DONE"); return; }
    store.advance(key, row.batchId(), row.stageNo() + 1, next.size(), "RUNNING");
    enqueueStage(new Context(key.tenant(), row.actor(), key.event()), row.sourceType(), row.sourceId(), row.member(),
        row.sourceVersion(), plan, next, row.traceId(), row.batchId(), row.parentEvent());
  }

  private void undo(OrchestrationPersistencePort.DeliveryKey key, OrchestrationPersistencePort.LockedActionSnapshot row,
      Context c, OperationPlan plan) {
    var original = OrchestrationPersistencePort.OriginalActionSnapshot.of(store.originalAction(key)).orElseThrow(SecurityException::new);
    String type = row.targetType();
    if (plan.branches().stream().noneMatch(b -> b.compensate() && TargetAction.CREATE.code().equals(b.action())
        && b.slot().equals(original.branchKey()) && type.equals(b.target())))
      throw new SecurityException();
    links.requireOperation(c, type, "list");
    links.requireOperation(c, type, TargetAction.SET_STATUS.code());
    var port = catalog.creations.get(type);
    if (port.inspect(c, original.targetId()).version() != original.targetVersion()) {
      finish(key, row, "UNDO_CONFLICT", null, null, null, null);
      return;
    }
    long updated = port.apply(c, TargetAction.SET_STATUS.code(), original.targetId(), original.targetVersion(),
        Map.of("enabled", "false"));
    finish(key, row, "COMPENSATED", original.targetId(), updated, null, null);
  }

  /** 消费并执行单条并行编排 Outbox 任务，包含幂等保护与自动补偿逻辑。 */
  void deliverOperation(UUID tenant, UUID job, UUID event) {
    var key = new OrchestrationPersistencePort.DeliveryKey(tenant.toString(), job.toString(), event.toString());
    var row = OrchestrationPersistencePort.LockedActionSnapshot.of(store.lockAction(key)).orElseThrow(SecurityException::new);
    if ("FAILED".equals(row.resultCode())) throw new SecurityException("ACTION_BATCH_CLOSED");
    if (!"QUEUED".equals(row.resultCode())) return;
    var trace = new ConfigurationTransaction.Trace(Objects.toString(row.traceId(), key.event()), key.event(),
        "undoCreate".equals(row.targetOp()));
    transaction.traced(trace, () -> { deliverLocked(key, row); return null; });
  }

  private void deliverLocked(OrchestrationPersistencePort.DeliveryKey key,
      OrchestrationPersistencePort.LockedActionSnapshot row) {
    String type = row.sourceType(), trigger = row.sourceOp(), id = row.sourceId();
    var c = new Context(key.tenant(), row.actor(), key.event());
    if (!platform.active(c) || !platform.memberKey(c).equals(row.member())) throw new SecurityException();
    var plan = publishedPlan(c, type, trigger);
    if (plan == null || !plan.enabled() || plan.revision() != row.revision()) {
      finish(key, row, "PLAN_CHANGED", null, null, null, null);
      return;
    }
    validateBranches(type, plan);
    if (catalog.preparations.containsKey(type) && catalog.preparations.get(type).eventCode().equals(trigger)) {
      var link = links.eventLink(c, type);
      var task = UUID.fromString(id);
      var values = link.preparationFacts(c, task);
      var selected = matchStage(plan, values, 1).stream()
          .filter(b -> b.slot().equals(row.branchKey()) && b.target().equals(row.targetType())
              && b.action().equals(row.targetOp()))
          .findFirst().orElseThrow(SecurityException::new);
      requirePreparation(c, type, selected.target());
      var value = values.get(selected.mapping().get(link.preparationInput().input()));
      if (value == null || value.isBlank()) throw new Rejection(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      link.prepare(c, task, UUID.fromString(key.id()), selected.target(), value);
      finish(key, row, "SUCCESS", key.id(), 0L, plan, values);
      return;
    }
    links.requireOperation(c, type, trigger);
    links.requireOperation(c, type, "list");
    var facts = catalog.creations.get(type).inspect(c, id);
    if (facts.version() != row.sourceVersion()) {
      finish(key, row, "SOURCE_CHANGED", null, null, null, null);
      return;
    }
    if ("undoCreate".equals(row.targetOp())) { undo(key, row, c, plan); return; }
    var branch = matchStage(plan, facts.fields(), row.stageNo()).stream()
        .filter(b -> b.slot().equals(row.branchKey()) && b.target().equals(row.targetType())
            && b.action().equals(row.targetOp()))
        .findFirst().orElseThrow(SecurityException::new);
    links.requireOperation(c, branch.target(), branch.action());
    links.requireOperation(c, branch.target(), "list");
    var values = new LinkedHashMap<String, String>();
    for (var pair : branch.mapping().entrySet()) {
      String from = pair.getValue();
      String value = Set.of("true", "false").contains(from) ? from : facts.fields().get(from);
      if (value == null) throw new SecurityException();
      if ("code".equals(pair.getKey())) value += branch.codeSuffix();
      if ("name".equals(pair.getKey())) value += branch.nameSuffix();
      values.put(pair.getKey(), value);
    }
    var previous = OrchestrationPersistencePort.PreviousActionSnapshot.of(store.previousAction(key));
    var port = catalog.creations.get(branch.target());
    String target;
    long next;
    if (TargetAction.CREATE.code().equals(branch.action())) {
      if (previous.isPresent()) { finish(key, row, "ALREADY_LINKED", null, null, null, null); return; }
      target = port.create(c, Map.copyOf(values));
      next = port.inspect(c, target).version();
    } else {
      if (previous.isEmpty()) { finish(key, row, "NO_LINK", null, null, null, null); return; }
      var prev = previous.get();
      target = prev.targetId();
      long basis = prev.targetVersion();
      if (prev.sourceVersion() >= facts.version() || port.inspect(c, target).version() != basis) {
        finish(key, row, "TARGET_CHANGED", null, null, null, null);
        return;
      }
      next = port.apply(c, branch.action(), target, basis, Map.copyOf(values));
    }
    finish(key, row, "SUCCESS", target, next, plan, facts.fields());
  }
}
