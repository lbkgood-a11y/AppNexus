package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.contracts.workflow.WorkflowDefinitionCatalog;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * 业务对象管理协调入口；按职责委托至平台目录治理、租户策略绑定、就绪诊断、扩展属性、
 * 跨对象协作、同步创建编排与并行操作编排七个高内聚用例服务。
 * <p>不直接读取业务表或执行业务动作，所有租户语句显式限定可信租户；同对象原子发布在此统一协调事务边界。
 */
public final class BusinessObjectService implements BusinessObjectManagement {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final TenantBindingService bindings;
  private final ReadinessDiagnosticsService diagnostics;
  private final ExtensionStudioService studio;
  private final RecordLinkService links;
  private final CreationPlanService creations;
  private final ParallelOperationPlanService parallelPlans;
  private final ConfigurationTransaction transaction;
  private final BusinessObjectPlatform platform;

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
      BusinessObjectPlatform platform, Supplier<WorkflowDefinitionCatalog> workflows, List<Provider> providers) {
    this.transaction = transaction;
    this.platform = platform;
    this.catalog = new DeclaredObjectCatalog(store, platform, providers);
    this.governance = new CatalogGovernanceService(catalog, store, transaction, codec, platform);
    this.bindings = new TenantBindingService(catalog, governance, store, store, transaction, codec, platform, workflows);
    this.diagnostics = new ReadinessDiagnosticsService(catalog, governance, bindings, store, store, codec);
    this.links = new RecordLinkService(catalog, governance, store, transaction, platform);
    this.studio = new ExtensionStudioService(catalog, governance, links, store, transaction, platform);
    this.creations = new CreationPlanService(catalog, governance, studio, links, store, store, transaction, codec, platform);
    this.parallelPlans = new ParallelOperationPlanService(catalog, governance, bindings, studio, links, creations,
        store, store, transaction, codec, platform);
    this.links.onPreparation((c, event) -> this.parallelPlans.dispatchPreparation(c, event.type(), event.recordId()));
  }

  /** 延迟装配公开打印目录，关闭打印不应影响纯直接行为。 */
  public void printing(Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing) {
    bindings.printing(printing);
  }

  /** {@inheritDoc} */
  @Override public List<InteractionContract> contracts() { return governance.contracts(); }

  /** {@inheritDoc} */
  @Override public List<com.appnexus.contracts.printing.BusinessPrinting.Scene> scenes(Context c, String type, String code) {
    return bindings.scenes(c, type, code);
  }

  /** {@inheritDoc} */
  @Override public List<Check> readiness(Context c, String type) { return diagnostics.readiness(c, type); }

  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> catalog(Context c, boolean global) { return governance.catalog(c, global); }

  /** {@inheritDoc} */
  @Override public Map<String, Object> pageRelationships(Context c, String type) { return governance.pageRelationships(c, type); }

  /** {@inheritDoc} */
  @Override public void savePageRelationships(Context c, String type, long revision, List<PageRelationship> list) {
    governance.savePageRelationships(c, type, revision, list);
  }

  /** {@inheritDoc} */
  @Override public void controlPage(Context c, String type, long revision, String operation, boolean enabled, String reason) {
    governance.controlPage(c, type, revision, operation, enabled, reason);
  }

  /** {@inheritDoc} */
  @Override public void verifyPageOperation(Context c, String type, String code, String operation) {
    governance.verifyPageOperation(c, type, code, operation);
  }

  /** {@inheritDoc} */
  @Override public void verifyPlatformCommandEntry(Context c, String type, String code, String operation) {
    governance.verifyPlatformCommandEntry(c, type, code, operation);
  }

  /** {@inheritDoc} */
  @Override public void activate(Context c, String type, long revision, boolean enabled) {
    governance.activate(c, type, revision, enabled);
  }

  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> grants(Context c, String type) { return governance.grants(c, type); }

  /** {@inheritDoc} */
  @Override public void grant(Context c, String type, String tenant, boolean enabled) {
    governance.grant(c, type, tenant, enabled);
  }

  /** {@inheritDoc} */
  @Override public Map<String, Object> configuration(Context c, String type) { return bindings.configuration(c, type); }

  /** {@inheritDoc} */
  @Override public List<WorkflowDefinitionCatalog.Option> options(Context c, String type, String operationCode) {
    return bindings.options(c, type, operationCode);
  }

  /** {@inheritDoc} */
  @Override public void save(Context c, String type, long revision, List<Binding> list) {
    bindings.save(c, type, revision, list);
  }

  /** {@inheritDoc} */
  @Override public void publish(Context c, String type, long revision) { bindings.publish(c, type, revision); }

  /** 复用原用例的 REQUIRED 事务和逐项授权，异常必须传播给最外层事务。 */
  @Override public void release(Context c, String type, Release input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      var plans = input.operations() == null ? List.<OperationPlan>of() : input.operations();
      if (plans.size() > parallelPlans.sourceTriggers(type).size()
          || plans.stream().anyMatch(p -> p == null || p.trigger() == null || !p.enabled())
          || plans.stream().map(OperationPlan::trigger).distinct().count() != plans.size()
          || (plans.isEmpty() && input.creation() == null && input.bindings() == null && input.link() == null))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      if (input.bindings() != null) {
        releasePermission(c, "save");
        releasePermission(c, "publish");
        bindings.save(c, type, input.revision(), input.bindings());
        bindings.publish(c, type, input.revision() + 1);
      }
      if (input.creation() != null) {
        releasePermission(c, "publishCreation");
        creations.publishCreation(c, type, input.creation());
      }
      if (!plans.isEmpty()) releasePermission(c, "publishOperations");
      for (var plan : plans.stream().sorted(Comparator.comparing(OperationPlan::trigger)).toList())
        parallelPlans.publishOperations(c, type, plan);
      if (input.link() != null) {
        if (!"_link".equals(input.link().fieldKey())) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        releasePermission(c, "configureStudio");
        studio.configureStudio(c, type, input.link());
      }
    });
  }

  /** 批次权限不能替代各分区的操作与页面准入。 */
  private void releasePermission(Context c, String code) {
    var op = catalog.action("BusinessObject", code);
    governance.verifyPageOperation(c, "BusinessObject", code, op.operationId());
    if (!platform.operationAllowed(c, op.operationId(), op.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
  }

  /** {@inheritDoc} */
  @Override public Resolution resolveOperation(Context c, String type, String operationCode, String object,
      long basis, Map<String, String> facts) {
    return bindings.resolveOperation(c, type, operationCode, object, basis, facts);
  }

  /** {@inheritDoc} */
  @Override public String configurationStatus(Context c, String type, String code, Map<String, String> facts) {
    return diagnostics.configurationStatus(c, type, code, facts);
  }

  /** {@inheritDoc} */
  @Override public Resolution verify(Context c, String id, String type, String object, long basis, Map<String, String> facts) {
    return bindings.verify(c, id, type, object, basis, facts);
  }

  /** {@inheritDoc} */
  @Override public Resolution verifyApproval(Context c, String id, String type, String object, long basis,
      Map<String, String> snapshot, String purpose, String entry) {
    return bindings.verifyApproval(c, id, type, object, basis, snapshot, purpose, entry);
  }

  /** {@inheritDoc} */
  @Override public Map<String, Object> studio(Context c, String type) { return studio.studio(c, type); }

  /** {@inheritDoc} */
  @Override public void configureStudio(Context c, String type, Extension input) { studio.configureStudio(c, type, input); }

  /** {@inheritDoc} */
  @Override public Map<String, Object> recordOptions(Context c, String type, UUID record, boolean supplementalOnly) {
    return studio.recordOptions(c, type, record, supplementalOnly);
  }

  /** {@inheritDoc} */
  @Override public UUID saveAttribute(Context c, String type, UUID record, Attribute input, boolean supplementalOnly) {
    return studio.saveAttribute(c, type, record, input, supplementalOnly);
  }

  /** {@inheritDoc} */
  @Override public UUID runLink(Context c, String type, UUID record, long revision, LinkInput input) {
    return links.runLink(c, type, record, revision, input);
  }

  /** {@inheritDoc} */
  @Override public Map<String, Object> creationPlan(Context c, String type) { return creations.creationPlan(c, type); }

  /** {@inheritDoc} */
  @Override public void publishCreation(Context c, String type, CreationRule input) { creations.publishCreation(c, type, input); }

  /** {@inheritDoc} */
  @Override public void afterCreate(Context c, String type, String id, Supplier<Map<String, String>> facts) {
    creations.afterCreate(c, type, id, facts);
  }

  /** {@inheritDoc} */
  @Override public void dispatchPreparation(Context c, String type, UUID task) { parallelPlans.dispatchPreparation(c, type, task); }

  /** {@inheritDoc} */
  @Override public Map<String, Object> operationPlans(Context c, String type) { return parallelPlans.operationPlans(c, type); }

  /** {@inheritDoc} */
  @Override public void publishOperations(Context c, String type, OperationPlan input) { parallelPlans.publishOperations(c, type, input); }

  /** {@inheritDoc} */
  @Override public void afterOperation(Context c, String type, String operation, String id, long version) {
    parallelPlans.afterOperation(c, type, operation, id, version);
  }

  /** {@inheritDoc} */
  @Override public List<Map<String, Object>> traceOperations(Context c, String type, UUID trace) {
    return parallelPlans.traceOperations(c, type, trace);
  }

  /** {@inheritDoc} */
  @Override public void abandonOperation(UUID tenant, UUID job, UUID event) { parallelPlans.abandonOperation(tenant, job, event); }

  /** {@inheritDoc} */
  @Override public void deliverOperation(UUID tenant, UUID job, UUID event) { parallelPlans.deliverOperation(tenant, job, event); }
}
