package com.appnexus.platform.configuration.internal.domain.scheduledtask;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * 单次或固定间隔的计划规则。固定间隔以 UTC 锚点为基准，
 * 按实际经过时间推进，因此时区偏移变化不会改变间隔。
 *
 * @param startsAt 单次触发时间或重复触发锚点，必须对齐 UTC 分钟
 * @param intervalMinutes 间隔分钟数，正整数表示重复执行，0 表示单次执行
 */
public record AnchoredTriggerRule(Instant startsAt, int intervalMinutes) {

    /**
     * 校验锚点精度与重复间隔。
     *
     * @throws IllegalArgumentException 锚点未对齐分钟或间隔为负数
     * @throws NullPointerException 未提供锚点
     */
    public AnchoredTriggerRule {
        Objects.requireNonNull(startsAt, "必须指定触发锚点");
        if (!startsAt.equals(startsAt.truncatedTo(ChronoUnit.MINUTES))) {
            throw new IllegalArgumentException("触发锚点必须对齐分钟");
        }
        if (intervalMinutes < 0) {
            throw new IllegalArgumentException("触发间隔不能为负数");
        }
    }

    /**
     * 查找严格晚于给定时刻的下一次触发，用于预览和推进计划游标。
     *
     * @param after UTC 下界，结果不包含该时刻
     * @return 下一触发时刻；单次计划已到期时返回空
     */
    public Optional<Instant> nextAfter(Instant after) {
        if (after.isBefore(startsAt)) {
            return Optional.of(startsAt);
        }
        if (intervalMinutes == 0) {
            return Optional.empty();
        }
        return latestAtOrBefore(after).map(tick -> tick.plus(intervalMinutes, ChronoUnit.MINUTES));
    }

    /**
     * 找到截至扫描基准时刻的最后一次触发。按锚点直接计算，
     * 避免长时间停机后逐分钟遍历历史触发点。
     *
     * @param through UTC 上界，包含该时刻
     * @return 最近一次触发时刻；尚未到达锚点时返回空
     */
    public Optional<Instant> latestAtOrBefore(Instant through) {
        if (through.isBefore(startsAt)) {
            return Optional.empty();
        }
        if (intervalMinutes == 0) {
            return Optional.of(startsAt);
        }
        long elapsedMinutes = Duration.between(startsAt, through).toMinutes();
        long elapsedWholeIntervals = elapsedMinutes - elapsedMinutes % intervalMinutes;
        return Optional.of(startsAt.plus(elapsedWholeIntervals, ChronoUnit.MINUTES));
    }
}
