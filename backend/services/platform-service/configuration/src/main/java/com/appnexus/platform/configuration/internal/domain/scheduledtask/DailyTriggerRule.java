package com.appnexus.platform.configuration.internal.domain.scheduledtask;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * 每日固定本地分钟。夏令时跳过不存在的时刻，重叠时取第一次出现的时刻。
 * @param zone 计划 IANA 时区
 * @param time 当地时间，分钟粒度
 */
public record DailyTriggerRule(ZoneId zone, LocalTime time) {
    /** @return 严格晚于基准时刻的首个触发时间 */
    public Instant nextAfter(Instant instant) {
        var date = instant.atZone(zone).toLocalDate();
        for (;;) {
            var candidate = atDate(date);
            if (candidate != null && candidate.isAfter(instant)) return candidate;
            date = date.plusDays(1);
        }
    }

    /** @return 不晚于基准时刻的最近触发时间 */
    public Instant latestAtOrBefore(Instant instant) {
        var date = instant.atZone(zone).toLocalDate();
        for (;;) {
            var candidate = atDate(date);
            if (candidate != null && !candidate.isAfter(instant)) return candidate;
            date = date.minusDays(1);
        }
    }

    private Instant atDate(LocalDate day) {
        var local = day.atTime(time);
        var offsets = zone.getRules().getValidOffsets(local);
        return offsets.isEmpty() ? null : local.toInstant(offsets.getFirst());
    }
}
