package com.appnexus.platform.businessobject.port;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 租户策略绑定、发布历史与幂等解析持久化子端口。
 * <p>隔离草稿编辑、不可变版本快照及运行期解析记录，提供强类型视图以避免上层散落弱类型字段解析。
 */
public interface TenantBindingPort {
  /** 租户绑定草稿与当前发布版本快照。 */
  record DraftSnapshot(long revision, int publishedVersion, Object draft, Object audit) {
    /** 将存储行转换为强类型草稿快照。 */
    public static DraftSnapshot fromRow(Map<String, Object> row) {
      return new DraftSnapshot(
          row.get("revision") instanceof Number n ? n.longValue() : -1L,
          row.get("published_version") instanceof Number n ? n.intValue() : 0,
          row.get("draft"),
          row.get("audit"));
    }
    /** 从单行查询结果提取草稿快照。 */
    public static Optional<DraftSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
  }

  /** 租户已发布配置指针与快照。 */
  record PublishedSnapshot(int publishedVersion, Object published) {
    /** 将存储行转换为强类型发布快照。 */
    public static PublishedSnapshot fromRow(Map<String, Object> row) {
      return new PublishedSnapshot(
          row.get("published_version") instanceof Number n ? n.intValue() : 0,
          row.get("published"));
    }
    /** 从单行查询结果提取发布快照。 */
    public static Optional<PublishedSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
  }

  /** 不可变发布历史版本快照。 */
  record VersionSnapshot(int version, int descriptorVersion, Object bindings, Map<?, ?> audit, String createdAt) {
    /** 将存储行转换为强类型历史快照。 */
    public static VersionSnapshot fromRow(Map<String, Object> row) {
      var auditBlock = row.get("audit") instanceof Map<?, ?> block ? block : Map.of();
      String created = Objects.toString(auditBlock.get("createdAt"), Objects.toString(row.get("createdAt"), ""));
      return new VersionSnapshot(
          ((Number) row.get("version")).intValue(),
          ((Number) row.get("descriptorVersion")).intValue(),
          row.get("bindings"),
          auditBlock,
          created);
    }
    /** 批量转换历史版本快照列表。 */
    public static List<VersionSnapshot> listOf(List<Map<String, Object>> rows) {
      return rows == null ? List.of() : rows.stream().map(VersionSnapshot::fromRow).toList();
    }
  }

  /** 幂等绑定解析记录强类型快照。 */
  record ResolutionSnapshot(
      String id, String objectType, String objectId, long basisVersion, int configurationVersion,
      String definitionId, int definitionVersion, Object facts, String operationCode,
      String service, String sceneCode, String dataContract) {
    /** 将存储行转换为强类型解析快照。 */
    public static ResolutionSnapshot fromRow(Map<String, Object> row) {
      return new ResolutionSnapshot(
          row.get("id").toString(),
          Objects.toString(row.get("object_type"), null),
          Objects.toString(row.get("object_id"), null),
          ((Number) row.get("basis_version")).longValue(),
          ((Number) row.get("configuration_version")).intValue(),
          Objects.toString(row.get("definition_id"), null),
          row.get("definition_version") == null ? 0 : ((Number) row.get("definition_version")).intValue(),
          row.get("facts"),
          row.get("operation_code").toString(),
          row.get("service").toString(),
          Objects.toString(row.get("scene_code"), null),
          Objects.toString(row.get("data_contract"), null));
    }
    /** 从单行查询结果提取幂等解析快照。 */
    public static Optional<ResolutionSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
  }

  /** 读取租户已发布配置，不加锁且不创建记录。 */
  List<Map<String, Object>> publishedConfiguration(String tenant, String type);
  /** 读取租户草稿及发布版本，不隐式初始化。 */
  List<Map<String, Object>> configuration(String tenant, String type);
  /** 读取强类型草稿配置快照。 */
  default Optional<DraftSnapshot> findConfiguration(String tenant, String type) {
    var rows = configuration(tenant, type);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(DraftSnapshot.fromRow(rows.getFirst()));
  }
  /** 首次创建租户草稿，冲突返回零行。 */
  int createDraft(String tenant, String type, String draft);
  /** 按版本更新草稿，不发布。 */
  int updateDraft(String draft, String tenant, String type, long revision);
  /** 排他锁定配置，必须在用例事务内调用。 */
  List<Map<String, Object>> lockConfiguration(String tenant, String type);
  /** 排他锁定并返回强类型草稿快照。 */
  default Optional<DraftSnapshot> lockConfigurationSnapshot(String tenant, String type) {
    var rows = lockConfiguration(tenant, type);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(DraftSnapshot.fromRow(rows.getFirst()));
  }
  /** 追加不可变发布版本，与发布指针同事务。 */
  int appendConfigurationVersion(String tenant, String type, int version, int descriptorVersion, String bindings, String actor);
  /** 推进发布指针，调用方须持有配置排他锁。 */
  int publishConfiguration(String draft, String published, int version, String tenant, String type);
  /** 按可信租户和账号读取幂等解析记录。 */
  List<Map<String, Object>> resolutionByRequest(String tenant, String actor, String request);
  /** 按请求键读取强类型解析快照。 */
  default Optional<ResolutionSnapshot> findResolutionByRequest(String tenant, String actor, String request) {
    var rows = resolutionByRequest(tenant, actor, request);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(ResolutionSnapshot.fromRow(rows.getFirst()));
  }
  /** 共享锁固定发布快照，必须在解析事务内调用。 */
  List<Map<String, Object>> sharePublishedConfiguration(String tenant, String type);
  /** 共享锁读取强类型已发布快照。 */
  default Optional<PublishedSnapshot> sharePublishedSnapshot(String tenant, String type) {
    var rows = sharePublishedConfiguration(tenant, type);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(PublishedSnapshot.fromRow(rows.getFirst()));
  }
  /** 读取租户最近已发布的不可变版本快照（最多 20 条，按版本倒序）。 */
  default List<Map<String, Object>> configurationVersions(String tenant, String type) { return List.of(); }
  /** 读取强类型发布历史快照列表。 */
  default List<VersionSnapshot> findConfigurationVersions(String tenant, String type) {
    return configurationVersions(tenant, type).stream().map(VersionSnapshot::fromRow).toList();
  }
  /** 读取已发布配置对应代码契约版本。 */
  Integer descriptorVersion(String tenant, String type, Object version);
  /** 插入幂等解析记录，唯一冲突保留原记录供复核。 */
  int createResolution(String id, String tenant, String actor, String request, String type, String object, long basis,
      Object version, String definition, Integer definitionVersion, String facts, String operation, String service,
      String scene, String contract);
  /** 重读幂等记录，缺失作为存储异常拒绝。 */
  Map<String, Object> requiredResolutionByRequest(String tenant, String actor, String request);
  /** 重读强类型幂等解析快照。 */
  default ResolutionSnapshot requireResolutionSnapshot(String tenant, String actor, String request) {
    return ResolutionSnapshot.fromRow(requiredResolutionByRequest(tenant, actor, request));
  }
  /** 只读预检已发布配置及版本，不取得业务写锁。 */
  List<Map<String, Object>> publishedConfigurationState(String tenant, String type);
  /** 只读预检强类型已发布快照。 */
  default Optional<PublishedSnapshot> findPublishedState(String tenant, String type) {
    var rows = publishedConfigurationState(tenant, type);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(PublishedSnapshot.fromRow(rows.getFirst()));
  }
  /** 按可信租户与账号读取解析记录，避免跨主体访问。 */
  List<Map<String, Object>> resolutionById(String tenant, String actor, String id);
  /** 按标识读取强类型解析快照。 */
  default Optional<ResolutionSnapshot> findResolutionById(String tenant, String actor, String id) {
    var rows = resolutionById(tenant, actor, id);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(ResolutionSnapshot.fromRow(rows.getFirst()));
  }
}
