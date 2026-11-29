package com.example.gymlog

import com.example.gymlog.data.CardioRecordEntity
import com.example.gymlog.data.CardioStatsLogic
import com.example.gymlog.data.SessionDetail
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WorkoutSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * 有氧统计口径：只算 `cardio_records`，不与整场训练时长/计时器重复，周期与首页一致。
 */
class CardioStatsTest {
    private val sunday = LocalDate.of(2026, 11, 29)

    @Test
    fun weekStartsMondayAndPreviousWeekIsFullySeparate() {
        assertEquals(20_780L to 20_786L, CardioStatsLogic.weekRange(sunday))
        assertEquals(20_773L to 20_779L, CardioStatsLogic.previousWeekRange(sunday))
        val (monthStart, monthEnd) = CardioStatsLogic.monthRange(sunday)
        assertEquals(LocalDate.of(2026, 11, 1).toEpochDay(), monthStart)
        assertEquals(LocalDate.of(2026, 11, 30).toEpochDay(), monthEnd)
    }

    @Test
    fun summarizeCountsOnlyCardioRecordsInRange() {
        val sessions = listOf(
            detail(
                day = 20_780L,
                sessionMillis = 3_600_000L,
                cardio = listOf(cardio("c1", 20_780L, 1_200_000L, 3_521L)),
            ),
            detail(
                day = 20_782L,
                sessionMillis = 0L,
                cardio = listOf(cardio("c2", 20_782L, 600_000L, null)),
            ),
            detail(
                day = 20_770L,
                sessionMillis = 900_000L,
                cardio = listOf(cardio("out", 20_770L, 300_000L, 1_000L)),
            ),
        )
        val week = CardioStatsLogic.summarize(sessions, 20_780L, 20_786L)
        assertEquals(1_800_000L, week.totalMillis)
        assertEquals(2, week.count)
        assertEquals(3_521L, week.distanceMeters)
    }

    @Test
    fun sessionDurationAndTimersNeverDoubleCount() {
        // Session 总时长 1 小时、其中含 20 分钟有氧：有氧统计只报 20 分钟
        val sessions = listOf(
            detail(
                day = 20_781L,
                sessionMillis = 3_600_000L,
                cardio = listOf(cardio("c1", 20_781L, 1_200_000L, null)),
            ),
        )
        val stats = CardioStatsLogic.summarize(sessions, 20_780L, 20_786L)
        assertEquals(1_200_000L, stats.totalMillis)
    }

    @Test
    fun emptyRangeIsZero() {
        val stats = CardioStatsLogic.summarize(emptyList(), 1L, 2L)
        assertEquals(0L, stats.totalMillis)
        assertEquals(0, stats.count)
        assertEquals(0L, stats.distanceMeters)
    }

    private fun detail(
        day: Long,
        sessionMillis: Long,
        cardio: List<CardioRecordEntity>,
    ) = SessionDetail(
        session = WorkoutSessionEntity(
            id = "session-$day",
            dateEpochDay = day,
            note = null,
            createdAt = 1L,
            durationMillis = sessionMillis,
        ),
        exercises = emptyList(),
        cardioRecords = cardio,
    )

    private fun cardio(id: String, day: Long, millis: Long, distance: Long?) = CardioRecordEntity(
        id = id,
        sessionId = "session-$day",
        exerciseId = "ex-run",
        exerciseNameSnapshot = "跑步",
        trackingTypeSnapshot = TrackingType.CARDIO_CONTINUOUS.storage,
        exerciseDraftId = "draft-$id",
        dateEpochDay = day,
        durationMillis = millis,
        distanceMeters = distance,
    )
}
