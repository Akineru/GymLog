package com.example.gymlog.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** 一段日期里的有氧合计：累计时长、条数、累计距离（没记录距离的条不参与）。 */
data class CardioStats(
    val totalMillis: Long = 0L,
    val count: Int = 0,
    val distanceMeters: Long = 0L,
)

/**
 * 有氧统计口径（与力量完全分开）：
 *
 * - 只累加 `cardio_records.durationMillis`，**不**读 `workout_sessions.durationMillis`，
 *   也**不**读 `timer_records`，所以整场训练时长不会被重复计入。
 * - 有氧不计入训练组数、容量与 PR（那几条链路只查 `workout_sets`）。
 * - 周期口径与首页/日历一致：周从周一开始，月按自然月。
 */
object CardioStatsLogic {
    fun summarize(
        sessions: List<SessionDetail>,
        startEpochDay: Long,
        endEpochDay: Long,
    ): CardioStats {
        var totalMillis = 0L
        var count = 0
        var distanceMeters = 0L
        for (detail in sessions) {
            for (row in detail.cardioRecords) {
                if (row.dateEpochDay < startEpochDay || row.dateEpochDay > endEpochDay) continue
                totalMillis += row.durationMillis.coerceAtLeast(0L)
                count += 1
                distanceMeters += row.distanceMeters?.coerceAtLeast(0L) ?: 0L
            }
        }
        return CardioStats(totalMillis = totalMillis, count = count, distanceMeters = distanceMeters)
    }

    fun weekRange(date: LocalDate): Pair<Long, Long> {
        val start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return start.toEpochDay() to start.plusDays(6).toEpochDay()
    }

    /** 上一完整周：本周一 − 7 .. 本周一 − 1，用于雷达图周期对比。 */
    fun previousWeekRange(date: LocalDate): Pair<Long, Long> {
        val start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
        return start.toEpochDay() to start.plusDays(6).toEpochDay()
    }

    fun monthRange(date: LocalDate): Pair<Long, Long> {
        val month = YearMonth.from(date)
        return month.atDay(1).toEpochDay() to month.atEndOfMonth().toEpochDay()
    }
}
