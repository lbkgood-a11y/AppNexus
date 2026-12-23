package com.appnexus.platform.businessobject.port;

import com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * 同步创建编排、并行操作计划、可靠投递批次与链路追踪持久化子端口。
 * <p>提供强类型投递任务、批次汇聚、前置执行与补偿候选项快照，消除编排应用层对裸 {@code Map} 键名与数值强转的依赖。
 */
public interface OrchestrationPersistencePort {
  /** 入队只记录真实来源、操作者、版本和目标，不持久化受控原文。 */
  record Job(String actor, String member, String type, String op, String record, long version, long revision,
             String slot, String target, String action, String trace, String batch, String parent, int stage, boolean undo) {}

  /** 可信投递三元组，必须由平台消费者提供。 */
  record DeliveryKey(String tenant, String id, String event) {}

  /** 同步创建编排持久化快照。 */
  record CreationSnapshot(long revision, boolean enabled, String target, int sourceVersion, int targetVersion,
                          Object mapping, String codeSuffix, String nameSuffix, Map<String, Object> raw) {
    /** 将存储行转换为强类型同步创建快照。 */
    public static CreationSnapshot fromRow(Map<String, Object> row) {
      return new CreationSnapshot(
          ((Number) row.get("revision")).longValue(),
          Boolean.TRUE.equals(row.get("enabled")) || Integer.valueOf(1).equals(row.get("enabled")),
          (String) row.get("target"),
          ((Number) row.get("sourceVersion")).intValue(),
          ((Number) row.get("targetVersion")).intValue(),
          row.get("mapping"),
          (String) row.get("codeSuffix"),
          (String) row.get("nameSuffix"),
          row);
    }
    /** 从单行查询结果提取同步创建快照。 */
    public static Optional<CreationSnapshot> firstOf(List<Map<String, Object>> rows) {
      return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(fromRow(rows.getFirst()));
    }
    /** 批量转换同步创建快照列表。 */
    public static List<CreationSnapshot> listOf(List<Map<String, Object>> rows) {
      return rows == null ? List.of() : rows.stream().map(CreationSnapshot::fromRow).toList();
    }
  }

  /** 已锁定的异步投递分支快照。 */
  record LockedActionSnapshot(String batchId, String traceId, String sourceType, String sourceOp, String sourceId,
                              long sourceVersion, String actor, String member, long revision, String branchKey,
                              String targetType, String targetOp, String parentEvent, int stageNo, String resultCode) {
    /** 将存储行转换为强类型锁定分支快照。 */
    public static LockedActionSnapshot fromRow(Map<String, Object> row) {
      return new LockedActionSnapshot(
          (String) row.get("batchId"),
          (String) row.get("traceId"),
          (String) row.get("sourceType"),
          (String) row.get("sourceOp"),
          (String) row.get("sourceId"),
          row.get("sourceVersion") instanceof Number n ? n.longValue() : 0L,
          (String) row.get("actor"),
          (String) row.get("member"),
          row.get("revision") instanceof Number n ? n.longValue() : 0L,
          (String) row.get("branchKey"),
          (String) row.get("targetType"),
          (String) row.get("targetOp"),
          (String) row.get("parentEvent"),
          row.get("stageNo") instanceof Number n ? n.intValue() : 0,
          Objects.toString(row.get("resultCode"), ""));
    }
    /** 将可空锁定行转换为强类型分支快照。 */
    public static Optional<LockedActionSnapshot> of(Map<String, Object> row) {
      return row == null || row.isEmpty() ? Optional.empty() : Optional.of(fromRow(row));
    }
  }

  /** 批次阶段汇聚计数快照。 */
  record BatchJoinSnapshot(int remaining, int failed) {
    /** 将存储行转换为强类型汇聚快照。 */
    public static BatchJoinSnapshot fromRow(Map<String, Object> row) {
      return new BatchJoinSnapshot(
          ((Number) row.get("remaining")).intValue(),
          ((Number) row.get("failed")).intValue());
    }
  }

  /** 同一分支上次成功创建/更新的目标记录快照。 */
  record PreviousActionSnapshot(String targetId, long targetVersion, long sourceVersion) {
    /** 将存储行转换为强类型前置执行快照。 */
    public static PreviousActionSnapshot fromRow(Map<String, Object> row) {
      return new PreviousActionSnapshot(
          (String) row.get("targetId"),
          ((Number) row.get("targetVersion")).longValue(),
          ((Number) row.get("sourceVersion")).longValue());
    }
    /** 将可空前置记录转换为强类型快照。 */
    public static Optional<PreviousActionSnapshot> of(Map<String, Object> row) {
      return row == null || row.isEmpty() ? Optional.empty() : Optional.of(fromRow(row));
    }
  }

  /** 补偿动作对应的原始成功执行快照。 */
  record OriginalActionSnapshot(String branchKey, String targetId, long targetVersion) {
    /** 将存储行转换为强类型原执行快照。 */
    public static OriginalActionSnapshot fromRow(Map<String, Object> row) {
      return new OriginalActionSnapshot(
          (String) row.get("branchKey"),
          (String) row.get("targetId"),
          ((Number) row.get("targetVersion")).longValue());
    }
    /** 将可空原始执行记录转换为强类型快照。 */
    public static Optional<OriginalActionSnapshot> of(Map<String, Object> row) {
      return row == null || row.isEmpty() ? Optional.empty() : Optional.of(fromRow(row));
    }
  }

  /** 批次失败后待补偿的目标候选项快照。 */
  record UndoCandidateSnapshot(String targetType, String originalEvent) {
    /** 将存储行转换为强类型补偿候选快照。 */
    public static UndoCandidateSnapshot fromRow(Map<String, Object> row) {
      return new UndoCandidateSnapshot(
          (String) row.get("targetType"),
          (String) row.get("originalEvent"));
    }
    /** 批量转换待补偿候选列表。 */
    public static List<UndoCandidateSnapshot> listOf(List<Map<String, Object>> rows) {
      return rows == null ? List.of() : rows.stream().map(UndoCandidateSnapshot::fromRow).toList();
    }
  }

  /** 读取最近十条同步创建发布快照，lock 仅供发布事务使用。 */
  List<Map<String, Object>> creationHistory(String tenant, String type, boolean lock);
  /** 读取强类型同步创建历史快照列表。 */
  default List<CreationSnapshot> findCreationHistory(String tenant, String type, boolean lock) {
    return creationHistory(tenant, type, lock).stream().map(CreationSnapshot::fromRow).toList();
  }
  /** 已授权来源创建事务中读取当前版本，不向业务用户开放管理目录。 */
  List<Map<String, Object>> liveCreation(String tenant, String type, BooleanSupplier allowed);
  /** 读取强类型当前生效同步创建快照。 */
  default Optional<CreationSnapshot> findLiveCreation(String tenant, String type, BooleanSupplier allowed) {
    var rows = liveCreation(tenant, type, allowed);
    return rows == null || rows.isEmpty() ? Optional.empty() : Optional.of(CreationSnapshot.fromRow(rows.getFirst()));
  }
  /** 追加不可变同步创建快照，JSON 来自校验后的映射。 */
  int insertCreation(String tenant, String type, String actor, CreationRule rule, String json);
  /** 日志仅保存操作和来源键，不保存字段映射值。 */
  void appendCreationRun(String tenant, String type, String record, String operation, String actor, long revision,
      String result, BooleanSupplier allowed);

  /** 已授权管理人员读取单一触发操作的最新版本。 */
  Map<String, Object> operationPlan(String tenant, String type, String op);
  /** 追加不可变并行编排配置，修订冲突返回零。 */
  int appendOperation(String tenant, String type, String op, long revision, String json, String actor);
  /** 在业务事务中锁定读取执行规则。 */
  Map<String, Object> livePlan(String tenant, String type, String op, BooleanSupplier allowed);
  /** 原业务事务内写入一条独立 Outbox 投递和对应分支。 */
  void enqueueAction(String tenant, Job job);
  /** 真实消费事务内核验系统操作并锁定分支。 */
  Map<String, Object> lockAction(DeliveryKey key);
  /** 锁定并返回强类型分支快照。 */
  default Optional<LockedActionSnapshot> lockActionSnapshot(DeliveryKey key) {
    var row = lockAction(key);
    return row == null || row.isEmpty() ? Optional.empty() : Optional.of(LockedActionSnapshot.fromRow(row));
  }
  /** 最近一次该分支已完成的真实目标记录。 */
  Map<String, Object> previousAction(DeliveryKey key);
  /** 读取强类型前置执行快照。 */
  default Optional<PreviousActionSnapshot> findPreviousAction(DeliveryKey key) {
    var row = previousAction(key);
    return row == null || row.isEmpty() ? Optional.empty() : Optional.of(PreviousActionSnapshot.fromRow(row));
  }
  /** 目标写入与独立确认共用事务。 */
  void completeAction(DeliveryKey key, String result, String target, Long version);
  /** 最近 50 个分支，不含业务原文。 */
  List<Map<String, Object>> actionRuns(String tenant, String type);

  /** 首次命中时创建汇聚批次，计数仅包含实际入队的分支。 */
  void startBatch(String tenant, String batch, String trace, String actor, int remaining);
  /** 任务完成后以批次行锁串行汇聚，只有剩余计数归零的事务可以推进。 */
  Map<String, Object> arrive(DeliveryKey key, String batch, int stage, boolean failed);
  /** 批次汇聚并返回强类型剩余/失败计数。 */
  default BatchJoinSnapshot arriveSnapshot(DeliveryKey key, String batch, int stage, boolean failed) {
    return BatchJoinSnapshot.fromRow(arrive(key, batch, stage, failed));
  }
  /** 仅由最后完成的分支推进级别或结束批次。 */
  void advance(DeliveryKey key, String batch, int stage, int remaining, String state);
  /** 授权范围内的历史成功创建，补偿时再次读取目标校验版本。 */
  List<Map<String, Object>> undoCandidates(DeliveryKey key, String batch);
  /** 读取强类型待补偿目标列表。 */
  default List<UndoCandidateSnapshot> findUndoCandidates(DeliveryKey key, String batch) {
    return undoCandidates(key, batch).stream().map(UndoCandidateSnapshot::fromRow).toList();
  }
  /** 仅在服务端按原成功事件定位补偿目标。 */
  Map<String, Object> originalAction(DeliveryKey key);
  /** 读取强类型原始执行快照。 */
  default Optional<OriginalActionSnapshot> findOriginalAction(DeliveryKey key) {
    var row = originalAction(key);
    return row == null || row.isEmpty() ? Optional.empty() : Optional.of(OriginalActionSnapshot.fromRow(row));
  }
  /** 全链路节点及消费尝试，不含字段原值。 */
  List<Map<String, Object>> traceRows(String tenant, String type, String trace);
  /** 从提供方已授权聚合键定位可靠事件实际回执，不允许按任意外部标识检索。 */
  List<Map<String, Object>> deliveryReceipts(String tenant, String type, String trace, String source, String eventType,
      String subject, BooleanSupplier allowed);
}
