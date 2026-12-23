package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * 项目持久化行到领域聚合头与基础时间值的映射工具。
 */
final class ProjectRows {
    private ProjectRows() {
    }

    /**
     * @param row 至少含 id、status、pendingAction、approvalState、approvalRound、revisionNo、修订指针、终止信息与 version
     * @return 领域项目头
     */
    static TradeProject state(Map<String, Object> row) {
        Object approval = row.get("approvalState");
        return new TradeProject(
                uuid(row.get("id")),
                TradeProject.Status.valueOf((String) row.get("status")),
                TradeProject.Action.valueOf((String) row.get("pendingAction")),
                approval == null ? null : TradeProject.ApprovalState.valueOf((String) approval),
                ((Number) row.get("approvalRound")).intValue(),
                uuid(row.get("currentRevisionId")),
                uuid(row.get("workingRevisionId")),
                ((Number) row.get("revisionNo")).intValue(),
                date(row.get("terminationDate")),
                (String) row.get("terminationReason"),
                ((Number) row.get("version")).longValue());
    }

    /** @param value UUID 字符串或 null @return UUID 或 null */
    static UUID uuid(Object value) {
        return value == null ? null : UUID.fromString(value.toString());
    }

    /** @param value ISO 日期或 sql.Date 或 null @return LocalDate 或 null */
    static LocalDate date(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate local) {
            return local;
        }
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return LocalDate.parse(value.toString());
    }

    /** @param value 数据库 UTC 时间 @return Instant 或 null */
    static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof LocalDateTime local) {
            return local.toInstant(ZoneOffset.UTC);
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        return Instant.parse(value.toString());
    }
}
