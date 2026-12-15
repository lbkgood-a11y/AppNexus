package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.supplychain.agreement.domain.Agreement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * 协议持久化行到领域状态的固定映射。头状态只来自已锁定或已授权的行，
 * 标识统一使用规范 UUID 文本，时间按数据库 UTC 会话语义还原为瞬时。
 */
final class AgreementRows {
    private AgreementRows() {
    }

    /**
     * @param row 协议头投影，至少包含状态、事项、审批、版本、修订指针、终止信息和乐观锁
     * @return 领域协议头
     */
    static Agreement state(Map<String, Object> row) {
        Object approval = row.get("approvalState");
        Object date = row.get("terminationDate");
        return new Agreement(Agreement.Status.valueOf((String) row.get("status")),
                Agreement.Action.valueOf((String) row.get("pendingAction")),
                approval == null ? null : Agreement.ApprovalState.valueOf((String) approval),
                ((Number) row.get("approvalRound")).intValue(), ((Number) row.get("revisionNo")).intValue(),
                uuid(row.get("currentRevisionId")), uuid(row.get("workingRevisionId")),
                date == null ? null : LocalDate.parse(date.toString()), (String) row.get("terminationReason"),
                ((Number) row.get("version")).longValue());
    }

    /** @param value UUID 文本或空 @return 规范 UUID 或空 */
    static UUID uuid(Object value) {
        return value == null ? null : UUID.fromString(value.toString());
    }

    /** @param value ISO 业务日期或空 @return 业务日期或空 */
    static LocalDate date(Object value) {
        return value == null ? null : LocalDate.parse(value.toString());
    }

    /**
     * @param value 数据库返回的 UTC 时间
     * @return 对应瞬时；驱动按 UTC 会话返回时间戳或本地日期时间
     */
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
        throw new IllegalStateException("AGREEMENT_DATABASE_TIME_UNSUPPORTED");
    }
}
