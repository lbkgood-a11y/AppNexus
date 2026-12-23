package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.BusinessObjectPlatform;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.platform.businessobject.internal.application.configuration.DeclaredObjectCatalog.fail;
import com.appnexus.platform.businessobject.BusinessObjectManagement.Attribute;
import com.appnexus.platform.businessobject.BusinessObjectManagement.Extension;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules.GovernanceTier;
import com.appnexus.platform.businessobject.port.ConfigurationTransaction;
import com.appnexus.platform.businessobject.port.ExtensionStudioPort;
import java.util.*;

/**
 * 业务对象扩展字段定义与原单补充属性用例服务。
 * <p>仅依赖 {@link ExtensionStudioPort} 窄端口，负责租户扩展字段登记、协作开关维护、
 * 原单补充属性授权读写与自动触发协作时的日期校验委派。
 */
final class ExtensionStudioService {
  private final DeclaredObjectCatalog catalog;
  private final CatalogGovernanceService governance;
  private final RecordLinkService links;
  private final ExtensionStudioPort store;
  private final ConfigurationTransaction transaction;
  private final BusinessObjectPlatform platform;

  ExtensionStudioService(DeclaredObjectCatalog catalog, CatalogGovernanceService governance,
      RecordLinkService links, ExtensionStudioPort store, ConfigurationTransaction transaction,
      BusinessObjectPlatform platform) {
    this.catalog = catalog;
    this.governance = governance;
    this.links = links;
    this.store = store;
    this.transaction = transaction;
    this.platform = platform;
  }

  /** 配置态许可：要求租户配置管理身份且对象已授权本租户，仅用于配置查看与发布。 */
  void permitConfiguration(Context c, String type, String record, boolean write) {
    store.authorizeStudio(c.tenantId(), type, record, write,
        () -> platform.tenantAdministrator(c) && catalog.granted(c.tenantId(), type));
  }

  /** 业务运行态许可：仅在已通过来源记录或下游业务操作鉴权后签发，不再要求配置管理权。 */
  void permitBusiness(Context c, String type, String record, boolean write) {
    store.authorizeStudio(c.tenantId(), type, record, write,
        () -> platform.active(c) && catalog.granted(c.tenantId(), type));
  }

  /** 读取对象扩展字段定义、协作目标元数据与最近脱敏运行摘要。 */
  Map<String, Object> studio(Context c, String type) {
    catalog.manage(c, type);
    return transaction.call(() -> {
      permitConfiguration(c, type, null, false);
      var link = catalog.links.get(type);
      return Map.of("definitions", store.studioFields(c.tenantId(), type),
          "runs", store.studioRuns(c.tenantId(), type),
          "target", link == null ? "" : link.target(),
          "mappingKeys", link == null ? List.of() : link.mappingKeys(),
          "lookupOperation", link == null ? "" : link.lookupOperation(),
          "prerequisiteOutcomes", link == null ? Map.of() : link.prerequisiteOutcomes());
    });
  }

  /** 登记不可变扩展字段或更新受控跨对象协作开关（_link）。 */
  void configureStudio(Context c, String type, Extension input) {
    transaction.run(() -> {
      catalog.manage(c, type);
      permitConfiguration(c, type, null, true);
      String key = input.fieldKey(), kind = input.fieldType(), label = input.label();
      String tenant = c.tenantId();
      if ("_link".equals(key)) {
        var link = catalog.links.get(type);
        if (link == null || !Set.of("ON", "OFF", "AUTO").contains(kind)) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        if (!"OFF".equals(kind)) links.publicationTarget(c, type);
        // 目标和来源映射由 Provider 固定；自动触发字段只能选租户已登记且当前可写的日期扩展字段。
        if ("AUTO".equals(kind)) {
          if (label == null || !label.matches("ext_[a-z][a-z0-9_]{0,59}")) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          var triggerField = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(tenant, type, label));
          if (triggerField.isEmpty() || !"DATE".equals(triggerField.get().fieldType()))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          if (platform.extensionProtection(c, type).modes().containsKey(label))
            fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
          label = link.target() + "|" + label;
          if (label.length() > 100) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        } else {
          label = link.target();
        }
        // 只存受控扩展字段键，禁止保存业务模板值、敏感业务身份或客户端指定的来源主键。
        var mapping = input.mapping() == null ? Map.<String, String>of() : input.mapping();
        if (!mapping.isEmpty()) {
          if ("OFF".equals(kind) || !link.mappingKeys().containsAll(mapping.keySet()))
            fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
          for (String source : mapping.values()) {
            if (source == null || !source.matches("ext_[a-z][a-z0-9_]{0,59}"))
              fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
            var field = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(tenant, type, source));
            if (field.isEmpty() || !"TEXT".equals(field.get().fieldType()))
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
      var prior = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(tenant, type, key));
      if (input.revision() == -1 && prior.isEmpty()) {
        if (store.addExtension(tenant, type, key, kind, label, c.actorId()) != 1)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      } else if (!"_link".equals(key) || input.revision() < 0
          || store.changeLink(label, tenant, type, kind, c.actorId(), input.revision()) != 1)
        fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
      catalog.audit(c, type, "STUDIO");
    });
  }

  /** 原单补充属性按业务记录授权执行，不要求调用方持有业务对象配置管理权。 */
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

  /** 读取单据补充属性定义、受保护投影值与可选业务办理选项。 */
  Map<String, Object> recordOptions(Context c, String type, UUID record, boolean supplementalOnly) {
    return transaction.call(() -> {
      if (supplementalOnly) supplementalAccess(c, type, record, false);
      var options = supplementalOnly ? Map.of() : links.requireTarget(c, type).options(c, record);
      permitBusiness(c, type, null, false);
      permitBusiness(c, type, record.toString(), false);
      var protection = platform.extensionProtection(c, type);
      String autoField = "";
      var definitions = new ArrayList<Map<String, Object>>();
      for (var field : ExtensionStudioPort.ExtensionDefinitionSnapshot.listOf(store.studioFields(c.tenantId(), type))) {
        if ("_link".equals(field.fieldKey()) && "AUTO".equals(field.fieldType())) {
          String[] head = field.label().split("#", 2)[0].split("\\|", 2);
          if (head.length == 2) autoField = head[1];
        } else if (field.fieldKey().startsWith("ext_")) {
          definitions.add(field.raw());
        }
      }
      var projected = new ArrayList<Map<String, Object>>();
      for (var row : ExtensionStudioPort.ExtensionValueSnapshot.listOf(store.extensionValues(c.tenantId(), type, record.toString()))) {
        String value = protection.display(row.fieldKey(), row.fieldValue());
        if (value == null) continue;
        var safe = new LinkedHashMap<>(row.raw());
        safe.put("fieldValue", value);
        projected.add(safe);
      }
      return Map.of("options", options, "definitions", List.copyOf(definitions), "autoField", autoField,
          "values", projected, "restrictions", protection.modes());
    });
  }

  /** 保存原单补充属性；命中自动触发日期规则时同事务执行受控跨对象协作。 */
  UUID saveAttribute(Context c, String type, UUID record, Attribute input, boolean supplementalOnly) {
    if (supplementalOnly && (input.arrival() != null || input.linkRevision() != null))
      fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
    var link = supplementalOnly ? null : links.requireTarget(c, type);
    try {
      return transaction.call(() -> {
        if (supplementalOnly) supplementalAccess(c, type, record, true);
        permitBusiness(c, type, null, true);
        var rule = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(c.tenantId(), type, "_link"));
        boolean auto = rule.isPresent()
            && "AUTO".equals(rule.get().fieldType())
            && (catalog.links.get(type).target() + "|" + input.fieldKey())
                .equals(rule.get().label().split("#", 2)[0]);
        if (supplementalOnly && auto) fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        if (auto) {
          governance.verifyPageOperation(c, "BusinessObject", "runLink", "BusinessObject.runLink");
          if (input.arrival() == null || input.arrival().requestId() == null || !link.accepts(input.arrival(), true)
              || input.linkRevision() == null || input.revision() != -1
              || input.linkRevision() != rule.get().revision())
            fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        } else if (input.arrival() != null || input.linkRevision() != null)
          fail(409, "BUSINESS_OBJECT_VERSION_CONFLICT");
        if (!supplementalOnly) links.requireTarget(c, type).options(c, record);
        permitBusiness(c, type, record.toString(), true);
        String key = input.fieldKey(), value = input.value(), tenant = c.tenantId();
        if (key == null || !key.matches("ext_[a-z][a-z0-9_]{0,59}") || value == null || value.isBlank()
            || value.length() > 200 || value.codePoints().anyMatch(Character::isISOControl))
          fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        if (platform.extensionProtection(c, type).modes().containsKey(key)) fail(403, "BUSINESS_OBJECT_ACCESS_DENIED");
        var definition = ExtensionStudioPort.ExtensionDefinitionSnapshot.firstOf(store.lockExtension(tenant, type, key));
        if (definition.isEmpty()) fail(400, "BUSINESS_OBJECT_INPUT_INVALID");
        switch (definition.get().fieldType()) {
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
        // 自动触发日期的业务时区与日期边界交由对应业务对象 RecordLink 契约核验，避免平台硬编码行业时区。
        link.validateAutoTriggerValue(definition.get().fieldType(), value);
        var task = links.executeMapped(c, type, record, input.arrival(), rule.get().label(), link);
        links.recordRun(c, type, input.arrival().requestId().toString(), link.target(), input.linkRevision(), "AUTO_SUCCESS");
        return task;
      });
    } catch (RuntimeException error) {
      if (input.arrival() != null && input.arrival().requestId() != null
          && input.linkRevision() != null && input.linkRevision() >= 0) {
        transaction.run(() -> {
          permitBusiness(c, type, null, true);
          links.recordRun(c, type, input.arrival().requestId().toString(), link.target(), input.linkRevision(),
              error instanceof Rejection ? "AUTO_REJECTED" : "AUTO_FAILED");
        });
      }
      throw error;
    }
  }
}
