package com.appnexus.platform.businessobject.port;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * 扩展字段定义、原单补充属性与受控协作运行记录持久化子端口。
 * <p>集中维护扩展定义锁定、值读写及同事务授权边界，提供强类型快照以避免业务用例散落字段强转。
 */
public interface ExtensionStudioPort {
  /** 扩展字段或协作开关定义快照。 */
  record ExtensionDefinitionSnapshot(String fieldKey, String fieldType, String label, long revision, Map<String, Object> raw) {
    /** 将存储行转换为强类型扩展定义快照。 */
    public static ExtensionDefinitionSnapshot fromRow(Map<String, Object> row) {
      return new ExtensionDefinitionSnapshot(
          Objects.toString(row.get("fieldKey"), ""),
          Objects.toString(row.get("fieldType"), ""),
          Objects.toString(row.get("label"), ""),
          row.get("revision") instanceof Number n ? n.longValue() : 0L,
          row);
    }
    /** 从单行查询结果提取扩展定义快照。 */
    public static Optional<ExtensionDefinitionSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
    /** 批量转换扩展定义快照列表。 */
    public static List<ExtensionDefinitionSnapshot> listOf(List<Map<String, Object>> rows) {
      return rows == null ? List.of() : rows.stream().map(ExtensionDefinitionSnapshot::fromRow).toList();
    }
  }

  /** 单据扩展属性值快照。 */
  record ExtensionValueSnapshot(String fieldKey, String fieldValue, long revision, Map<String, Object> raw) {
    /** 将存储行转换为强类型扩展值快照。 */
    public static ExtensionValueSnapshot fromRow(Map<String, Object> row) {
      return new ExtensionValueSnapshot(
          Objects.toString(row.get("fieldKey"), ""),
          row.get("fieldValue") instanceof String s ? s : null,
          row.get("revision") instanceof Number n ? n.longValue() : 0L,
          row);
    }
    /** 批量转换扩展值快照列表。 */
    public static List<ExtensionValueSnapshot> listOf(List<Map<String, Object>> rows) {
      return rows == null ? List.of() : rows.stream().map(ExtensionValueSnapshot::fromRow).toList();
    }
  }

  /** 按租户读取对象字段及单一目标开关。 */
  List<Map<String, Object>> studioFields(String tenant, String type);
  /** 读取强类型扩展字段与协作开关定义列表。 */
  default List<ExtensionDefinitionSnapshot> findStudioFields(String tenant, String type) {
    return studioFields(tenant, type).stream().map(ExtensionDefinitionSnapshot::fromRow).toList();
  }
  /** 锁定指定定义以复核修订号。 */
  List<Map<String, Object>> lockExtension(String tenant, String type, String key);
  /** 锁定并返回强类型扩展定义快照。 */
  default Optional<ExtensionDefinitionSnapshot> lockExtensionSnapshot(String tenant, String type, String key) {
    var rows = lockExtension(tenant, type, key);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(ExtensionDefinitionSnapshot.fromRow(rows.getFirst()));
  }
  /** 首次登记不可变字段或协作开关。 */
  int addExtension(String tenant, String type, String key, String kind, String label, String actor);
  /** 按修订号修改协作开关。 */
  int changeLink(String label, String tenant, String type, String kind, String actor, long revision);
  /** 读取最近五十条脱敏协作运行结果。 */
  List<Map<String, Object>> studioRuns(String tenant, String type);
  /** 按请求键和结果登记协作运行结果。 */
  int recordRun(String tenant, String type, String request, String operation, long revision, String result, String actor);
  /** 按已授权主键查询业务补充属性。 */
  List<Map<String, Object>> extensionValues(String tenant, String type, String record);
  /** 读取强类型业务补充属性快照列表。 */
  default List<ExtensionValueSnapshot> findExtensionValues(String tenant, String type, String record) {
    return extensionValues(tenant, type, record).stream().map(ExtensionValueSnapshot::fromRow).toList();
  }
  /** 写入首次扩展属性。 */
  int addValue(String tenant, String type, String record, String key, String value, String actor);
  /** 按修订号修改独立补充属性。 */
  int changeValue(String tenant, String type, String record, String key, String value, String actor, long revision);
  /** 在当前事务中绑定租户、对象及可选原单的读写许可。 */
  void authorizeStudio(String tenant, String type, String record, boolean write, BooleanSupplier allowed);
  /** 在已授权的原单内锁定字段，返回当前修订号，无值时返回空。 */
  Long lockValueRevision(String tenant, String type, String record, String key);
}
