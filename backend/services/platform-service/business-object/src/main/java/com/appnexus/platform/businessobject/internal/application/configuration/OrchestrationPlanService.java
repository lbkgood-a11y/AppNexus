package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.BusinessObjectManagement.*;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules.GovernanceTier;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * 业务对象扩展属性、跨对象协作、主档同步创建与并行编排用例服务。
 * <p>覆盖受控扩展配置、原单补充属性、同步创建规划、并行操作计划、可靠投递与授权链路追踪。
 */
final class OrchestrationPlanService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final TenantBindingService bindings;
  private final ConfigurationStore store;
  private final ConfigurationTransaction transaction;
  private final ConfigurationCodec codec;
  private final BusinessObjectPlatform platform;

  OrchestrationPlanService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      TenantBindingService bindings, ConfigurationStore store, ConfigurationTransaction transaction,
      ConfigurationCodec codec, BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.governance = governance;
    this.bindings = bindings;
    this.store = store;
    this.transaction = transaction;
    this.codec = codec;
    this.platform = platform;
  }

  /** 配置态许可：要求租户配置管理身份且对象已授权本租户，仅用于配置查看与发布。 */
  private void permit(Context c, String type, String record, boolean write) {
    store.authorizeStudio(c.tenantId(), type, record, write,
        () -> platform.tenantAdministrator(c) && catalog.granted(c.tenantId(), type));
  }

  /** 业务运行态许可：仅在已通过来源记录或下游业务操作鉴权后签发，不再要求配置管理权。 */
  private void permitBusiness(Context c, String type, String record, boolean write) {
    store.authorizeStudio(c.tenantId(), type, record, write,
        () -> platform.active(c) && catalog.granted(c.tenantId(), type));
  }

  /** 在运行准入之后取得可用事件端口，缺少执行器时拒绝投递。 */
  private PreparationLink eventLink(Context c, String type) {
    if (requireTarget(c, type) instanceof PreparationLink link) return link;
    throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
  }

  /** 仅投影通用执行器实际支持且由目标端口和对象共同声明的操作。 */
  private List<String> targetActions(String type) {
    var port = catalog.creations.get(type);
    if (port == null) return List.of();
    var declared = catalog.descriptor(type).operations().stream().map(Operation::operationCode)
        .collect(java.util.stream.Collectors.toSet());
    return port.targetOperations().stream().filter(Set.of("create", "update", "setStatus")::contains)
        .filter(declared::contains).filter(code -> !"update".equals(code) || !port.updateInputs().isEmpty())
        .sorted().toList();
  }

  /** 统一操作元数据来自原 Provider，节点发现不产生运行许可。 */
  private Map<String, Object> nodeContract(Operation op) {
    var contract = op.interaction();
    return Map.of("operationId", op.operationId(), "action", op.operationCode(), "contract", contract.code(),
        "version", contract.version(), "trigger", contract.trigger().name(),
        "nameZh", op.nameZh(), "nameEn", op.nameEn());
  }

  Map<String, Object> studio(Context c, String type) {
    catalog.manage(c, type);
    return transaction.call(() -> {
      permit(c, type, null, false);
      var link = catalog.links.get(type);
      return Map.of("definitions", store.studioFields(c.tenantId(), type),
          "runs", store.studioRuns(c.tenantId(), type), "target", link == null ? "" : link.target(),
          "mappingKeys", link == null ? List.of() : link.mappingKeys(),
          "lookupOperation", link == null ? "" : link.lookupOperation(),
          "prerequisiteOutcomes", link == null ? Map.of() : link.prerequisiteOutcomes());
    });
  }

  void configureStudio(Context c, String type, Extension input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      permit(c, type, null, true);
      String key = input.fieldKey(), kind = input.fieldType(), label = input.label();
      String tenant = c.tenantId();
      if ("_link".equals(key)) {
        var link = catalog.links.get(type);
        if (link == null || !Set.of("ON", "OFF", "AUTO").contains(kind)) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        if (!"OFF".equals(kind)) publicationTarget(c, type);
        // 目标和来源映射由 Provider 固定。触发字段只能选租户已登记且当前可写的日期。
        if ("AUTO".equals(kind)) {
          if (label == null || !label.matches("ext_[a-z][a-z0-9_]{0,59}")) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          var fields = store.lockExtension(tenant, type, label);
          if (fields.isEmpty() || !"DATE".equals(fields.getFirst().get("fieldType")))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          if (platform.extensionProtection(c, type).modes().containsKey(label))
            fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
          label = link.target() + "|" + label;
          if (label.length() > 100) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        } else label = link.target();
        // 原字段保留旧版前缀。只存字段键，禁止保存模板值、车辆身份或客户端指定的来源主键。
        var mapping = input.mapping() == null ? Map.<String, String>of() : input.mapping();
        if (!mapping.isEmpty()) {
          if ("OFF".equals(kind) || !link.mappingKeys().containsAll(mapping.keySet()))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          for (String source : mapping.values()) {
            if (source == null || !source.matches("ext_[a-z][a-z0-9_]{0,59}"))
              fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
            var field = store.lockExtension(tenant, type, source);
            if (field.isEmpty() || !"TEXT".equals(field.getFirst().get("fieldType")))
              fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
            if (platform.extensionProtection(c, type).modes().containsKey(source))
              fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
          }
          for (var destination : link.mappingKeys()) label += "#" + mapping.getOrDefault(destination, "");
          if (label.length() > 100) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
      } else {
        if (key == null || !key.matches("ext_[a-z][a-z0-9_]{0,59}") || label == null || label.isBlank()
            || label.length() > 100 || label.codePoints().anyMatch(Character::isISOControl)
            || !Set.of("TEXT", "NUMBER", "DATE").contains(kind)
            || catalog.descriptor(type).fields().stream().anyMatch(f -> f.key().equalsIgnoreCase(key)))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      }
      var prior = store.lockExtension(tenant, type, key);
      if (input.revision() == -1 && prior.isEmpty()) {
        if (store.addExtension(tenant, type, key, kind, label, c.actorId()) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (!"_link".equals(key) || input.revision() < 0
          || store.changeLink(label, tenant, type, kind, c.actorId(), input.revision()) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, "STUDIO");
    });
  }

  /** 按同一租户、原单及版本重新读取映射，禁止从受限字段向下游传值，禁止回退到客户端替代值。 */
  private LinkInput mapped(Context c, String type, UUID record, LinkInput input, Object label) {
    String[] parts = String.valueOf(label).split("#", -1);
    if (parts.length == 1) return input;
    var link = requireTarget(c, type);
    var keys = link.mappingKeys();
    if (parts.length != keys.size() + 1) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    permitBusiness(c, type, record.toString(), false);
    var restricted = platform.extensionProtection(c, type).modes();
    var sources = new LinkedHashMap<String, String>();
    for (int i = 1; i < parts.length; i++) if (!parts[i].isEmpty()) {
      if (restricted.containsKey(parts[i])) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
      if (store.lockValueRevision(c.tenantId(), type, record.toString(), parts[i]) == null)
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      sources.put(keys.get(i - 1), parts[i]);
    }
    var mapped = new HashMap<String, String>();
    for (var row : store.extensionValues(c.tenantId(), type, record.toString()))
      sources.forEach((key, source) -> {
        if (source.equals(row.get("fieldKey")) && row.get("fieldValue") instanceof String value)
          mapped.put(key, value);
      });
    if (mapped.size() != sources.size()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    var result = link.mapInput(input, Map.copyOf(mapped), link.options(c, record));
    if (!Objects.equals(result.requestId(), input.requestId())) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    return result;
  }

  /** 发布时检查两端管理权和声明关系，办理权在执行时按当前主体校验。 */
  private RecordLink publicationTarget(Context c, String type) {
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
  private RecordLink requireTarget(Context c, String type) {
    catalog.requireActive(c);
    if (!catalog.granted(c.tenantId(), type)) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    catalog.enabled(type);
    var link = catalog.links.get(type);
    if (link == null) throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    int split = link.target().lastIndexOf('.');
    requireCreationOperation(c, link.target().substring(0, split), link.target().substring(split + 1));
    return link;
  }

  /** 原单补充属性按业务记录授权执行，不再要求调用方持有业务对象配置管理权。 */
  private void supplementalAccess(Context c, String type, UUID record, boolean write) {
    catalog.requireActive(c);
    catalog.descriptor(type);
    if (catalog.tier(type) == GovernanceTier.SYSTEM_RESOURCE || !catalog.granted(c.tenantId(), type))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    catalog.enabled(type);
    var link = catalog.links.get(type);
    if (link == null) fail(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    link.authorizeSupplementalRecord(c, record, write);
  }

  Map<String, Object> recordOptions(Context c, String type, UUID record, boolean supplementalOnly) {
    return transaction.call(() -> {
      if (supplementalOnly) supplementalAccess(c, type, record, false);
      var options = supplementalOnly ? Map.of() : requireTarget(c, type).options(c, record);
      permitBusiness(c, type, null, false);
      permitBusiness(c, type, record.toString(), false);
      var protection = platform.extensionProtection(c, type);
      var allFields = store.studioFields(c.tenantId(), type);
      String autoField = "";
      var definitions = new ArrayList<Map<String, Object>>();
      for (var field : allFields) {
        String key = String.valueOf(field.get("fieldKey"));
        if ("_link".equals(key) && "AUTO".equals(field.get("fieldType"))) {
          String[] head = String.valueOf(field.get("label")).split("#", 2)[0].split("\\|", 2);
          if (head.length == 2) autoField = head[1];
        } else if (key.startsWith("ext_")) {
          definitions.add(field);
        }
      }
      var projected = new ArrayList<Map<String, Object>>();
      for (var row : store.extensionValues(c.tenantId(), type, record.toString())) {
        var key = (String) row.get("fieldKey");
        String value = protection.display(key, (String) row.get("fieldValue"));
        if (value == null) continue;
        var safe = new LinkedHashMap<>(row);
        safe.put("fieldValue", value);
        projected.add(safe);
      }
      return Map.of("options", options, "definitions", List.copyOf(definitions), "autoField", autoField,
          "values", projected, "restrictions", protection.modes());
    });
  }

  UUID saveAttribute(Context c, String type, UUID record, Attribute input, boolean supplementalOnly) {
    if (supplementalOnly && (input.arrival() != null || input.linkRevision() != null))
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    var link = supplementalOnly ? null : requireTarget(c, type);
    try {
      return transaction.call(() -> {
        if (supplementalOnly) supplementalAccess(c, type, record, true);
        permitBusiness(c, type, null, true);
        var cfg = store.lockExtension(c.tenantId(), type, "_link");
        var rule = cfg.isEmpty() ? Map.<String, Object>of() : cfg.getFirst();
        boolean auto = "AUTO".equals(rule.get("fieldType"))
            && (catalog.links.get(type).target() + "|" + input.fieldKey())
                .equals(String.valueOf(rule.get("label")).split("#", 2)[0]);
        if (supplementalOnly && auto) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        if (auto) {
          governance.verifyPageOperation(c, "BusinessObject", "runLink", "BusinessObject.runLink");
          if (input.arrival() == null || input.arrival().requestId() == null || !link.accepts(input.arrival(), true)
              || input.linkRevision() == null || input.revision() != -1
              || input.linkRevision() != ((Number) rule.get("revision")).longValue())
            fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        } else if (input.arrival() != null || input.linkRevision() != null)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        if (!supplementalOnly) requireTarget(c, type).options(c, record);
        permitBusiness(c, type, record.toString(), true);
        String key = input.fieldKey(), value = input.value(), tenant = c.tenantId();
        if (key == null || !key.matches("ext_[a-z][a-z0-9_]{0,59}") || value == null || value.isBlank()
            || value.length() > 200 || value.codePoints().anyMatch(Character::isISOControl))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        if (platform.extensionProtection(c, type).modes().containsKey(key)) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
        var definition = store.lockExtension(tenant, type, key);
        if (definition.isEmpty()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        switch (String.valueOf(definition.getFirst().get("fieldType"))) {
          case "NUMBER" -> {
            if (!value.matches("-?[0-9]{1,18}([.][0-9]{1,6})?")) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          }
          case "DATE" -> {
            try { java.time.LocalDate.parse(value); }
            catch (java.time.DateTimeException ex) { fail(400, "BUSINESS_OBJECT_INPUT_INVALID"); }
          }
          case "TEXT" -> {}
          default -> fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
        var exists = store.lockValueRevision(tenant, type, record.toString(), key) != null;
        if (!exists && input.revision() == -1) store.addValue(tenant, type, record.toString(), key, value, c.actorId());
        else if (input.revision() < 0
            || store.changeValue(tenant, type, record.toString(), key, value, c.actorId(), input.revision()) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        catalog.audit(c, type, "ATTRIBUTE");
        if (!auto) return null;
        // 到场业务日按仓储本地时区 Asia/Shanghai 判断，不接受未来日期。日期写入和下游登记共用 REQUIRED 事务，失败不得留下已触发的日期。
        if (!"DATE".equals(definition.getFirst().get("fieldType"))
            || java.time.LocalDate.parse(value).isAfter(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        var task = link.execute(c, record, mapped(c, type, record, input.arrival(), rule.get("label")),
            eventCallback(c, type, link));
        studioResult(c, type, input, link, "AUTO_SUCCESS");
        return task;
      });
    } catch (RuntimeException error) {
      if (input.arrival() != null && input.arrival().requestId() != null
          && input.linkRevision() != null && input.linkRevision() >= 0) {
        transaction.run(() -> {
          permitBusiness(c, type, null, true);
          studioResult(c, type, input, link, error instanceof Rejection ? "AUTO_REJECTED" : "AUTO_FAILED");
        });
      }
      throw error;
    }
  }

  /** 自动执行只留脱敏摘要，来源字段、车辆信息和失败正文不进入运行日志。 */
  private void studioResult(Context c, String type, Attribute input, RecordLink link, String result) {
    store.recordRun(c.tenantId(), type, input.arrival().requestId().toString(), link.target(),
        input.linkRevision(), result, c.actorId());
  }

  UUID runLink(Context c, String type, UUID record, long revision, LinkInput input) {
    var link = requireTarget(c, type);
    if (input == null || input.requestId() == null || !link.accepts(input, false) || revision < 0)
      throw new Rejection(400, "BUSINESS_OBJECT_INPUT_INVALID");
    try {
      return transaction.call(() -> {
        permitBusiness(c, type, null, true);
        var rows = store.lockExtension(c.tenantId(), type, "_link");
        if (rows.isEmpty() || !"ON".equals(rows.getFirst().get("fieldType"))
            || !link.target().equals(String.valueOf(rows.getFirst().get("label")).split("#", 2)[0])
            || ((Number) rows.getFirst().get("revision")).longValue() != revision)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        var id = requireTarget(c, type).execute(c, record,
            mapped(c, type, record, input, rows.getFirst().get("label")), eventCallback(c, type, link));
        store.recordRun(c.tenantId(), type, input.requestId().toString(), link.target(), revision, "SUCCESS",
            c.actorId());
        return id;
      });
    } catch (RuntimeException failure) {
      // 先回滚业务事务再写失败摘要。禁止保存异常原文、车辆标识和字段值。
      transaction.run(() -> {
        permitBusiness(c, type, null, true);
        store.recordRun(c.tenantId(), type, input.requestId().toString(), link.target(), revision,
            failure instanceof Rejection ? "REJECTED" : "FAILED", c.actorId());
      });
      throw failure;
    }
  }

  /** 以有向层级限制循环，父级编码不能被任意其他对象或字符串替代。 */
  private boolean compatible(String source, String target) {
    if (!catalog.creations.containsKey(source) || !catalog.creations.containsKey(target)) return false;
    var from = catalog.creations.get(source).schema();
    var to = catalog.creations.get(target).schema();
    return !from.outputs().isEmpty() && !to.inputs().isEmpty() && from.level() < to.level()
        && (to.parent().isEmpty() || source.equals(to.parent()));
  }

  Map<String, Object> creationPlan(Context c, String type) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      permit(c, type, null, false);
      var source = catalog.creations.get(type);
      var targets = new ArrayList<Map<String, Object>>();
      for (var entry : catalog.creations.entrySet()) {
        String target = entry.getKey();
        if (compatible(type, target) && catalog.granted(c.tenantId(), target)
            && Boolean.TRUE.equals(store.typeEnabled(target))) {
          var d = catalog.descriptor(target);
          targets.add(Map.of("type", target, "version", d.version(), "nameZh", d.nameZh(), "nameEn", d.nameEn(),
              "schema", entry.getValue().schema()));
        }
      }
      var history = new ArrayList<Map<String, Object>>();
      for (var row : store.creationHistory(c.tenantId(), type, false)) {
        var copy = new LinkedHashMap<>(row);
        copy.put("mapping", codec.facts(row.get("mapping")));
        history.add(copy);
      }
      return Map.of("outputs", source == null ? Map.of() : source.schema().outputs(),
          "targets", targets, "history", history);
    });
  }

  /** 持久化映射不信任客户端字段、目标版本或前端校验结果。 */
  private void validateCreation(String source, CreationRule rule) {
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

  private CreationRule rule(Map<String, Object> row) {
    return new CreationRule(((Number) row.get("revision")).longValue(),
        Boolean.TRUE.equals(row.get("enabled")) || Integer.valueOf(1).equals(row.get("enabled")),
        (String) row.get("target"), ((Number) row.get("sourceVersion")).intValue(),
        ((Number) row.get("targetVersion")).intValue(), codec.facts(row.get("mapping")),
        (String) row.get("codeSuffix"), (String) row.get("nameSuffix"));
  }

  void publishCreation(Context c, String type, CreationRule input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      permit(c, type, null, true);
      var history = store.creationHistory(c.tenantId(), type, true);
      var old = history.isEmpty() ? null : rule(history.getFirst());
      if (input.revision() != (old == null ? -1 : old.revision())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      if (input.enabled()) {
        validateCreation(type, input);
        catalog.requireReference(c, input.target());
        catalog.enabled(type);
        catalog.enabled(input.target());
        governance.verifyPageOperation(c, type, "create", type + ".create");
        governance.verifyPageOperation(c, input.target(), "create", input.target() + ".create");
      } else if (old == null || !old.enabled()) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      var body = input.enabled() ? input : old;
      var next = new CreationRule(input.revision() + 1, input.enabled(), body.target(), body.sourceVersion(),
          body.targetVersion(), body.mapping(), body.codeSuffix(), body.nameSuffix());
      if (store.insertCreation(c.tenantId(), type, c.actorId(), next, codec.encode(next.mapping())) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, next.enabled() ? "CREATION_PUBLISH" : "CREATION_STOP");
    });
  }

  /** 检查实际执行者的操作与页面准入，配置管理员身份不得替代业务身份。 */
  private void requireCreationOperation(Context c, String type, String code) {
    var op = catalog.action(type, code);
    if (!catalog.granted(c.tenantId(), type) || !platform.operationAllowed(c, op.operationId(), op.permissionCode()))
      fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
    catalog.enabled(type);
    governance.verifyPageOperation(c, type, code, op.operationId());
  }

  void afterCreate(Context c, String type, String id, Supplier<Map<String, String>> facts) {
    if (!catalog.creations.containsKey(type) || catalog.creations.get(type).schema().outputs().isEmpty()) return;
    var rows = store.liveCreation(c.tenantId(), type, () -> platform.active(c));
    if (rows.isEmpty()) return;
    var plan = rule(rows.getFirst());
    if (!plan.enabled()) return;
    transaction.afterRollback(() -> store.appendCreationRun(c.tenantId(), type, id, plan.target() + ".create",
        c.actorId(), plan.revision(), "CREATE_ROLLBACK", () -> platform.active(c)));
    validateCreation(type, plan);
    requireCreationOperation(c, type, "create");
    requireCreationOperation(c, type, "list");
    requireCreationOperation(c, plan.target(), "create");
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

  private java.util.function.Consumer<UUID> eventCallback(Context c, String type, RecordLink link) {
    return link instanceof PreparationLink ? id -> dispatchPreparation(c, type, id) : id -> {};
  }

  void dispatchPreparation(Context c, String type, UUID task) {
    var port = catalog.preparations.get(type);
    if (port == null) throw new Rejection(403, "BUSINESS_OBJECT_COMMAND_UNAVAILABLE");
    var plan = publishedPlan(c, type, port.eventCode());
    if (plan == null || !plan.enabled()) return;
    validateBranches(type, plan);
    var facts = eventLink(c, type).preparationFacts(c, task);
    var matched = matchStage(plan, facts, 1);
    if (matched.isEmpty()) return;
    for (var b : matched) requirePreparation(c, type, b.target());
    String batch = UUID.randomUUID().toString();
    store.startBatch(c.tenantId(), batch, batch, c.actorId(), matched.size());
    enqueueStage(c, type, task.toString(), platform.memberKey(c), 0, plan, matched, batch, batch, null);
  }

  private void requirePreparation(Context c, String type, String target) {
    var link = eventLink(c, type);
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
      if (!catalog.granted(c.tenantId(), key) || !Boolean.TRUE.equals(store.typeEnabled(key))) continue;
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

  private OperationPlan publishedPlan(Context c, String type, String trigger) {
    var row = store.livePlan(c.tenantId(), type, trigger, () -> platform.active(c));
    if (row == null || row.isEmpty()) return null;
    var plan = codec.operationPlan(row.get("snapshot"));
    if (!trigger.equals(plan.trigger())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
    return plan;
  }

  Map<String, Object> operationPlans(Context c, String type) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      permit(c, type, null, false);
      if (catalog.preparations.containsKey(type)) return preparationPlans(c, type, catalog.preparations.get(type));
      var source = catalog.creations.get(type);
      if (sourceTriggers(type).isEmpty()) return Map.of("supported", false);
      var targets = new ArrayList<Map<String, Object>>();
      for (var entry : catalog.creations.entrySet()) {
        String target = entry.getKey();
        var port = entry.getValue();
        if (!compatible(type, target) || targetActions(target).isEmpty() || !catalog.granted(c.tenantId(), target)
            || !Boolean.TRUE.equals(store.typeEnabled(target))) continue;
        var d = catalog.descriptor(target);
        targets.add(Map.of("type", target, "version", d.version(), "nameZh", d.nameZh(), "nameEn", d.nameEn(),
            "schema", port.schema(), "updateInputs", port.updateInputs(),
            "nodes", targetActions(target).stream().map(code -> nodeContract(catalog.action(target, code))).toList(),
            "actions", targetActions(target)));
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
          || !slots.add(branch.slot()) || branch.target() == null || !compatible(type, branch.target())
          || !targetActions(branch.target()).contains(branch.action()) || branch.mapping() == null)
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      if (catalog.descriptor(branch.target()).version() != branch.targetVersion())
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.action(branch.target(), branch.action());
      if (branch.stage() < 1 || branch.stage() > 4 || (branch.compensate()
          && (!"create".equals(branch.action()) || !targetActions(branch.target()).contains("setStatus"))))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      stages.add(branch.stage());
      if ("ELSE".equals(branch.operator()) && !fallback.add(branch.stage()))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      BranchConditions.validate(fields, branch);
      if ("create".equals(branch.action())) {
        validateCreation(type, new CreationRule(plan.revision(), true, branch.target(), plan.sourceVersion(),
            branch.targetVersion(), branch.mapping(), branch.codeSuffix(), branch.nameSuffix()));
        if (!codes.add(branch.target() + "/" + branch.codeSuffix().toLowerCase(Locale.ROOT)))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      } else {
        if (!"".equals(branch.codeSuffix()) || !"".equals(branch.nameSuffix()))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        if ("setStatus".equals(branch.action())) {
          if (!branch.mapping().keySet().equals(Set.of("enabled"))
              || !Set.of("enabled", "true", "false").contains(branch.mapping().get("enabled")))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        } else if ("update".equals(branch.action())) {
          if (branch.mapping().isEmpty()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          for (var pair : branch.mapping().entrySet()) {
            String target = pair.getKey(), origin = pair.getValue();
            var expected = catalog.creations.get(branch.target()).updateInputs().get(target);
            if (expected == null || origin == null || !fields.containsKey(origin)
                || !(expected.equals(fields.get(origin)) || ("TEXT".equals(expected) && "CODE".equals(fields.get(origin)))))
              fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          }
        } else fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      }
    }
    if (stages.size() != stages.last()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
  }

  void publishOperations(Context c, String type, OperationPlan input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      permit(c, type, null, true);
      if (input.trigger() == null || !sourceTriggers(type).contains(input.trigger()))
        fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
      var prior = store.operationPlan(c.tenantId(), type, input.trigger());
      var old = prior == null || prior.isEmpty() ? null : codec.operationPlan(prior.get("snapshot"));
      if (input.revision() != (old == null ? -1 : old.revision())) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      if (input.enabled()) {
        validateBranches(type, input);
        catalog.enabled(type);
        if (catalog.preparations.containsKey(type)) {
          publicationTarget(c, type);
          var link = catalog.preparations.get(type);
          for (var b : input.branches()) {
            catalog.requireReference(c, b.target());
            catalog.enabled(b.target());
            var code = link.preparationTargets().get(b.target());
            preparationOperation(b.target(), code);
          }
        } else {
          governance.verifyPageOperation(c, type, input.trigger(), type + "." + input.trigger());
          governance.verifyPageOperation(c, type, "list", type + ".list");
          for (var b : input.branches()) {
            catalog.requireReference(c, b.target());
            catalog.enabled(b.target());
            governance.verifyPageOperation(c, b.target(), b.action(), b.target() + "." + b.action());
            governance.verifyPageOperation(c, b.target(), "list", b.target() + ".list");
            if (b.compensate()) governance.verifyPageOperation(c, b.target(), "setStatus", b.target() + ".setStatus");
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

  void afterOperation(Context c, String type, String operation, String id, long version) {
    var source = catalog.creations.get(type);
    var parent = transaction.trace();
    if (parent != null && parent.undo()) return;
    if (source == null || source.schema().outputs().isEmpty() || !sourceTriggers(type).contains(operation)) return;
    var plan = publishedPlan(c, type, operation);
    if (plan == null || !plan.enabled()) return;
    validateBranches(type, plan);
    requireCreationOperation(c, type, operation);
    requireCreationOperation(c, type, "list");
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
    for (var b : matched) store.enqueueAction(c.tenantId(), new ConfigurationStore.Job(c.actorId(), member, type,
        plan.trigger(), id, version, plan.revision(), b.slot(), b.target(), b.action(), trace, batch, parent,
        b.stage(), b.compensate()));
  }

  private List<Map<String, Object>> visibleActionRuns(Context c, String type) {
    var allowed = new HashMap<String, Boolean>();
    return store.actionRuns(c.tenantId(), type).stream()
        .filter(row -> row.get("targetType") instanceof String target
            && allowed.computeIfAbsent(target, key -> catalog.granted(c.tenantId(), key)))
        .toList();
  }

  List<Map<String, Object>> traceOperations(Context c, String type, UUID trace) {
    return transaction.call(() -> {
      catalog.manage(c, type);
      permit(c, type, null, false);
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

  void abandonOperation(UUID tenant, UUID job, UUID event) {
    var key = new ConfigurationStore.DeliveryKey(tenant.toString(), job.toString(), event.toString());
    var row = store.lockAction(key);
    if (row == null || row.isEmpty()) throw new SecurityException();
    if (row.get("batchId") != null && "QUEUED".equals(row.get("resultCode")))
      finish(key, row, "FAILED", null, null, null, null);
  }

  private void finish(ConfigurationStore.DeliveryKey key, Map<String, Object> row, String result, String target,
      Long version, OperationPlan plan, Map<String, String> facts) {
    store.completeAction(key, result, target, version);
    String batch = (String) row.get("batchId");
    if (batch == null) return;
    int stage = ((Number) row.get("stageNo")).intValue();
    boolean success = "SUCCESS".equals(result) || "COMPENSATED".equals(result);
    var join = store.arrive(key, batch, stage, !success);
    if (((Number) join.get("remaining")).intValue() != 0) return;
    boolean failed = ((Number) join.get("failed")).intValue() > 0;
    if (stage == 0) {
      store.advance(key, batch, 0, 0, failed ? "REVIEW" : "COMPENSATED");
      return;
    }
    String trace = (String) row.get("traceId"), type = (String) row.get("sourceType"), member = (String) row.get("member");
    String id = (String) row.get("sourceId"), actor = (String) row.get("actor");
    long basis = ((Number) row.get("sourceVersion")).longValue();
    if (failed) {
      var candidates = store.undoCandidates(key, batch);
      if (candidates.isEmpty()) { store.advance(key, batch, stage, 0, "FAILED"); return; }
      store.advance(key, batch, 0, candidates.size(), "COMPENSATING");
      int index = 0;
      for (var candidate : candidates) {
        store.enqueueAction(key.tenant(), new ConfigurationStore.Job(actor, member, type, (String) row.get("sourceOp"),
            id, basis, ((Number) row.get("revision")).longValue(), "~undo" + (++index), (String) candidate.get("targetType"),
            "undoCreate", trace, batch, (String) candidate.get("originalEvent"), 0, false));
      }
      return;
    }
    var next = matchStage(Objects.requireNonNull(plan), Objects.requireNonNull(facts), stage + 1);
    if (next.isEmpty()) { store.advance(key, batch, stage, 0, "DONE"); return; }
    store.advance(key, batch, stage + 1, next.size(), "RUNNING");
    enqueueStage(new Context(key.tenant(), actor, key.event()), type, id, member, basis, plan, next, trace, batch,
        (String) row.get("parentEvent"));
  }

  private void undo(ConfigurationStore.DeliveryKey key, Map<String, Object> row, Context c, OperationPlan plan) {
    var original = store.originalAction(key);
    String type = (String) row.get("targetType");
    if (original == null || plan.branches().stream().noneMatch(b -> b.compensate() && "create".equals(b.action())
        && b.slot().equals(original.get("branchKey")) && type.equals(b.target())))
      throw new SecurityException();
    requireCreationOperation(c, type, "list");
    requireCreationOperation(c, type, "setStatus");
    String id = (String) original.get("targetId");
    long basis = ((Number) original.get("targetVersion")).longValue();
    var port = catalog.creations.get(type);
    if (port.inspect(c, id).version() != basis) {
      finish(key, row, "UNDO_CONFLICT", null, null, null, null);
      return;
    }
    long updated = port.apply(c, "setStatus", id, basis, Map.of("enabled", "false"));
    finish(key, row, "COMPENSATED", id, updated, null, null);
  }

  void deliverOperation(UUID tenant, UUID job, UUID event) {
    var key = new ConfigurationStore.DeliveryKey(tenant.toString(), job.toString(), event.toString());
    var row = store.lockAction(key);
    if (row == null || row.isEmpty()) throw new SecurityException();
    if ("FAILED".equals(row.get("resultCode"))) throw new SecurityException("ACTION_BATCH_CLOSED");
    if (!"QUEUED".equals(row.get("resultCode"))) return;
    var trace = new ConfigurationTransaction.Trace(Objects.toString(row.get("traceId"), key.event()), key.event(),
        "undoCreate".equals(row.get("targetOp")));
    transaction.traced(trace, () -> { deliverLocked(key, row); return null; });
  }

  private void deliverLocked(ConfigurationStore.DeliveryKey key, Map<String, Object> row) {
    String type = (String) row.get("sourceType"), trigger = (String) row.get("sourceOp"), id = (String) row.get("sourceId");
    var c = new Context(key.tenant(), (String) row.get("actor"), key.event());
    if (!platform.active(c) || !platform.memberKey(c).equals(row.get("member"))) throw new SecurityException();
    var plan = publishedPlan(c, type, trigger);
    if (plan == null || !plan.enabled() || plan.revision() != ((Number) row.get("revision")).longValue()) {
      finish(key, row, "PLAN_CHANGED", null, null, null, null);
      return;
    }
    validateBranches(type, plan);
    if (catalog.preparations.containsKey(type) && catalog.preparations.get(type).eventCode().equals(trigger)) {
      var link = eventLink(c, type);
      var task = UUID.fromString(id);
      var values = link.preparationFacts(c, task);
      var selected = matchStage(plan, values, 1).stream()
          .filter(b -> b.slot().equals(row.get("branchKey")) && b.target().equals(row.get("targetType"))
              && b.action().equals(row.get("targetOp")))
          .findFirst().orElseThrow(SecurityException::new);
      requirePreparation(c, type, selected.target());
      var value = values.get(selected.mapping().get(link.preparationInput().input()));
      if (value == null || value.isBlank()) throw new Rejection(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      link.prepare(c, task, UUID.fromString(key.id()), selected.target(), value);
      finish(key, row, "SUCCESS", key.id(), 0L, plan, values);
      return;
    }
    requireCreationOperation(c, type, trigger);
    requireCreationOperation(c, type, "list");
    var facts = catalog.creations.get(type).inspect(c, id);
    if (facts.version() != ((Number) row.get("sourceVersion")).longValue()) {
      finish(key, row, "SOURCE_CHANGED", null, null, null, null);
      return;
    }
    if ("undoCreate".equals(row.get("targetOp"))) { undo(key, row, c, plan); return; }
    var branch = matchStage(plan, facts.fields(), ((Number) row.get("stageNo")).intValue()).stream()
        .filter(b -> b.slot().equals(row.get("branchKey")) && b.target().equals(row.get("targetType"))
            && b.action().equals(row.get("targetOp")))
        .findFirst().orElseThrow(SecurityException::new);
    requireCreationOperation(c, branch.target(), branch.action());
    requireCreationOperation(c, branch.target(), "list");
    var values = new LinkedHashMap<String, String>();
    for (var pair : branch.mapping().entrySet()) {
      String from = pair.getValue();
      String value = Set.of("true", "false").contains(from) ? from : facts.fields().get(from);
      if (value == null) throw new SecurityException();
      if ("code".equals(pair.getKey())) value += branch.codeSuffix();
      if ("name".equals(pair.getKey())) value += branch.nameSuffix();
      values.put(pair.getKey(), value);
    }
    var previous = store.previousAction(key);
    var port = catalog.creations.get(branch.target());
    String target;
    long next;
    if ("create".equals(branch.action())) {
      if (previous != null && !previous.isEmpty()) { finish(key, row, "ALREADY_LINKED", null, null, null, null); return; }
      target = port.create(c, Map.copyOf(values));
      next = port.inspect(c, target).version();
    } else {
      if (previous == null || previous.isEmpty()) { finish(key, row, "NO_LINK", null, null, null, null); return; }
      target = (String) previous.get("targetId");
      long basis = ((Number) previous.get("targetVersion")).longValue();
      if (((Number) previous.get("sourceVersion")).longValue() >= facts.version()
          || port.inspect(c, target).version() != basis) {
        finish(key, row, "TARGET_CHANGED", null, null, null, null);
        return;
      }
      next = port.apply(c, branch.action(), target, basis, Map.copyOf(values));
    }
    finish(key, row, "SUCCESS", target, next, plan, facts.fields());
  }
}
