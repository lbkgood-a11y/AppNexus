package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.BusinessObjectPlatform;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.port.ConfigurationTransaction;
import com.appnexus.platform.businessobject.port.ExtensionStudioPort;
import java.util.*;
import java.util.function.BiConsumer;

/**
 * 跨对象受控协作链接执行与授权核验服务。
 * <p>集中负责手工/自动跨对象协作的目标操作鉴权、已锁定补充字段映射重读、协作命令委派及脱敏运行记录写入；
 * 仅依赖 {@link ExtensionStudioPort} 窄端口。
 */
final class RecordLinkService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final ExtensionStudioPort store;
  private final ConfigurationTransaction transaction;
  private final BusinessObjectPlatform platform;
  private BiConsumer<Context, PreparedEvent> preparationDispatcher = (c, event) -> {};

  /** 预备事件派发回调载荷，仅携带来源类型与已创建记录主键。 */
  record PreparedEvent(String type, UUID recordId) {}

  RecordLinkService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      ExtensionStudioPort store, ConfigurationTransaction transaction, BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.governance = governance;
    this.store = store;
    this.transaction = transaction;
    this.platform = platform;
  }

  /** 绑定异步预备事件派发回调，避免与并行编排服务产生构造循环。 */
  void onPreparation(BiConsumer<Context, PreparedEvent> dispatcher) {
    this.preparationDispatcher = Objects.requireNonNull(dispatcher);
  }

  /** 检查实际执行者的操作与页面准入，配置管理员身份不得替代业务身份。 */
  void requireOperation(Context c, String type, String code) {
    var op = catalog.action(type, code);
    if (!catalog.granted(c.tenantId(), type) || !platform.operationAllowed(c, op.operationId(), op.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    catalog.enabled(type);
    governance.verifyPageOperation(c, type, code, op.operationId());
  }

  /** 发布时检查两端管理权和声明关系，办理权在执行时按当前主体校验。 */
  RecordLink publicationTarget(Context c, String type) {
    catalog.manage(c, type);
    catalog.enabled(type);
    var link = catalog.links.get(type);
    if (link == null) throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    int split = link.target().lastIndexOf('.');
    String target = link.target().substring(0, split), code = link.target().substring(split + 1);
    catalog.requireReference(c, target);
    catalog.enabled(target);
    var op = catalog.action(target, code);
    governance.verifyPageOperation(c, target, code, op.operationId());
    return link;
  }

  /** 办理和消费均按当前主体重验对象授权，配置发布结果不能充当运行许可。 */
  RecordLink requireTarget(Context c, String type) {
    catalog.requireActive(c);
    if (!catalog.granted(c.tenantId(), type)) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    catalog.enabled(type);
    var link = catalog.links.get(type);
    if (link == null) throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    int split = link.target().lastIndexOf('.');
    requireOperation(c, link.target().substring(0, split), link.target().substring(split + 1));
    return link;
  }

  /** 在运行准入之后取得可用事件端口，缺少执行器时拒绝投递。 */
  PreparationLink eventLink(Context c, String type) {
    if (requireTarget(c, type) instanceof PreparationLink link) return link;
    throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
  }

  /** 写入脱敏协作运行结果摘要，禁止记录字段原文、敏感身份或异常正文。 */
  void recordRun(Context c, String type, String requestId, String target, long revision, String result) {
    store.recordRun(c.tenantId(), type, requestId, target, revision, result, c.actorId());
  }

  /** 在当前业务事务中重读锁定字段映射并委派目标用例执行。 */
  UUID executeMapped(Context c, String type, UUID record, LinkInput input, String label, RecordLink link) {
    var resolvedInput = mapped(c, type, record, input, label);
    java.util.function.Consumer<UUID> callback = link instanceof PreparationLink
        ? id -> preparationDispatcher.accept(c, new PreparedEvent(type, id))
        : id -> {};
    return link.execute(c, record, resolvedInput, callback);
  }

  /** 执行手工跨对象协作命令，失败回滚后独立记录脱敏拒绝/失败摘要。 */
  UUID runLink(Context c, String type, UUID record, long revision, LinkInput input) {
    var link = requireTarget(c, type);
    if (input == null || input.requestId() == null || !link.accepts(input, false) || revision < 0)
      throw new Rejection(400, "BUSINESS_OBJECT_INPUT_INVALID");
    try {
      return transaction.call(() -> {
        store.authorizeStudio(c.tenantId(), type, null, true,
            () -> platform.active(c) && catalog.granted(c.tenantId(), type));
        var rule = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(c.tenantId(), type, "_link"));
        if (rule.isEmpty() || !"ON".equals(rule.get().fieldType())
            || !link.target().equals(rule.get().label().split("#", 2)[0])
            || rule.get().revision() != revision)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        var id = executeMapped(c, type, record, input, rule.get().label(), requireTarget(c, type));
        recordRun(c, type, input.requestId().toString(), link.target(), revision, "SUCCESS");
        return id;
      });
    } catch (RuntimeException failure) {
      // 先回滚业务事务再写失败摘要；禁止保存异常原文、敏感业务标识和字段值。
      transaction.run(() -> {
        store.authorizeStudio(c.tenantId(), type, null, true,
            () -> platform.active(c) && catalog.granted(c.tenantId(), type));
        recordRun(c, type, input.requestId().toString(), link.target(), revision,
            failure instanceof Rejection ? "REJECTED" : "FAILED");
      });
      throw failure;
    }
  }

  /** 按同一租户、原单及版本重新读取映射，禁止从受限字段向下游传值，禁止回退到客户端替代值。 */
  private LinkInput mapped(Context c, String type, UUID record, LinkInput input, String label) {
    String[] parts = String.valueOf(label).split("#", -1);
    if (parts.length == 1) return input;
    var link = requireTarget(c, type);
    var keys = link.mappingKeys();
    if (parts.length != keys.size() + 1) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    store.authorizeStudio(c.tenantId(), type, record.toString(), false,
        () -> platform.active(c) && catalog.granted(c.tenantId(), type));
    var restricted = platform.extensionProtection(c, type).modes();
    var sources = new LinkedHashMap<String, String>();
    for (int i = 1; i < parts.length; i++) {
      if (!parts[i].isEmpty()) {
        if (restricted.containsKey(parts[i])) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
        if (store.lockValueRevision(c.tenantId(), type, record.toString(), parts[i]) == null)
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        sources.put(keys.get(i - 1), parts[i]);
      }
    }
    var mapped = new HashMap<String, String>();
    for (var row : ExtensionStudioPort.ExtensionValueSnapshot.listOf(store.extensionValues(c.tenantId(), type, record.toString()))) {
      sources.forEach((key, source) -> {
        if (source.equals(row.fieldKey()) && row.fieldValue() != null) mapped.put(key, row.fieldValue());
      });
    }
    if (mapped.size() != sources.size()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    var result = link.mapInput(input, Map.copyOf(mapped), link.options(c, record));
    if (!Objects.equals(result.requestId(), input.requestId())) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    return result;
  }
}
