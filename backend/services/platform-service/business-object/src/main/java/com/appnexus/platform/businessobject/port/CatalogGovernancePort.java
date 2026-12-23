package com.appnexus.platform.businessobject.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * 平台目录治理与入口管控持久化子端口。
 * <p>聚焦对象类型启停、页面入口关系覆写、入口管控审计及租户目录汇总视图，
 * 避免与策略绑定、扩展字段或并行编排存储耦合。
 */
public interface CatalogGovernancePort {
  /** 平台对象类型启停状态及乐观锁版本快照。 */
  record TypeStateSnapshot(boolean enabled, long revision) {
    /** 将底层存储行转换为强类型快照。 */
    public static TypeStateSnapshot fromRow(Map<String, Object> row) {
      return new TypeStateSnapshot(
          Boolean.TRUE.equals(row.get("enabled")),
          row.get("revision") instanceof Number n ? n.longValue() : 0L);
    }
    /** 从单行查询结果提取强类型快照。 */
    public static Optional<TypeStateSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
    /** 从页面关系状态行提取修订号。 */
    public static Optional<Long> revisionOf(List<Map<String, Object>> rows) {
      if (rows == null || rows.isEmpty()) return Optional.empty();
      return rows.getFirst().get("revision") instanceof Number n ? Optional.of(n.longValue()) : Optional.empty();
    }
  }

  /** 读取对象类型启用状态，未登记返回 false。 */
  Boolean typeEnabled(String type);
  /** 读取平台对象启用状态及并发版本原始行。 */
  List<Map<String, Object>> typeState(String type);
  /** 读取强类型平台对象启停状态快照。 */
  default Optional<TypeStateSnapshot> findTypeState(String type) {
    var rows = typeState(type);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(TypeStateSnapshot.fromRow(rows.getFirst()));
  }
  /** 读取平台入口管控并发版本。 */
  List<Map<String, Object>> pageRelationshipState(String type);
  /** 读取强类型平台入口管控修订号，无覆写记录时返回空。 */
  default Optional<Long> findPageRelationshipRevision(String type) {
    var rows = pageRelationshipState(type);
    if (rows == null || rows.isEmpty()) return Optional.empty();
    return rows.getFirst().get("revision") instanceof Number n ? Optional.of(n.longValue()) : Optional.empty();
  }
  /** 首次创建入口覆盖，冲突返回零行。 */
  int createPageRelationships(String type, String relationships, String disabled, String actor);
  /** 按版本更新入口覆盖，创建信息保持不变。 */
  int updatePageRelationships(String relationships, String disabled, String actor, String type, long revision);
  /** 追加入口启停原因，与覆盖更新同事务。 */
  int appendEntryControl(String type, String operation, boolean enabled, String reason, String actor);
  /** 读取平台入口禁用集合的持久化快照。 */
  List<Map<String, Object>> disabledOperations(String type);
  /** 确保对象类型记录存在，不覆盖既有状态。 */
  int ensureType(String type);
  /** 按版本更新启用状态，冲突返回零行。 */
  int updateTypeState(boolean enabled, String type, long revision);
  /** 统计所有对象的当前有效租户授权数量（仅 enabled=TRUE）。 */
  default Map<String, Integer> activeGrantCounts(String actor) { return Map.of(); }
  /** 批量读取所有对象已落库的平台入口禁用快照。 */
  default Map<String, Object> allDisabledOperations(String actor) { return Map.of(); }
  /** 为租户业务配置工作台目录汇总签发同事务只读许可。 */
  default void authorizeTenantCatalog(String tenant, BooleanSupplier allowed) {}
  /** 批量读取当前租户下全部业务对象的绑定草稿与已发布快照摘要。 */
  default List<Map<String, Object>> tenantConfigurations(String tenant) { return List.of(); }
  /** 批量读取当前租户下各业务对象最新修订的同步创建编排启停状态。 */
  default List<Map<String, Object>> tenantLatestCreations(String tenant) { return List.of(); }
  /** 批量读取当前租户下各业务对象的扩展字段与跨对象协作开关摘要。 */
  default List<Map<String, Object>> tenantExtensionSummaries(String tenant) { return List.of(); }
  /** 批量读取当前租户下各业务对象各触发操作最新修订的并行编排快照。 */
  default List<Map<String, Object>> tenantLatestOperationPlans(String tenant) { return List.of(); }
  /** 批量读取当前租户下各业务对象的编码器配置数量与启用数量。 */
  default Map<String, Map<String, Integer>> tenantEncoderSummaries(String tenant) { return Map.of(); }
  /** 读取对象已配置租户授权，不扩展租户资料权限。 */
  List<Map<String, Object>> tenantGrants(String actor, String type);
  /** 更新指定租户授权，与审计同事务。 */
  int saveTenantGrant(String tenant, String type, boolean enabled);
  /** 读取租户对象授权。 */
  Boolean tenantGranted(String tenant, String type);
  /** 追加配置操作审计，与配置变更同事务。 */
  int appendAudit(String tenant, String actor, String type, String action);
}
