package com.example.gymlog

import com.example.gymlog.data.BodyMeasurementEntity
import com.example.gymlog.data.CardioRecordEntity
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.RadarDimension
import com.example.gymlog.data.RadarMetric
import com.example.gymlog.data.RadarStatsLogic
import com.example.gymlog.data.SessionDetail
import com.example.gymlog.data.SessionExercise
import com.example.gymlog.data.StatsPeriod
import com.example.gymlog.data.StatsRange
import com.example.gymlog.data.StatsRangeSelection
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WorkoutSessionEntity
import com.example.gymlog.data.WorkoutSetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 六维雷达：只统计力量动作，三种口径共用同一套部位归类。 */
class RadarStatsTest {
    private val current = StatsPeriod(100L, 106L)
    private val previous = StatsPeriod(93L, 99L)
    private val selection = StatsRangeSelection(current, previous)
    private val noMeasurements = emptyList<BodyMeasurementEntity>()

    @Test
    fun onlySixStrengthDimensions() {
        assertEquals(6, RadarDimension.entries.size)
        assertEquals(
            listOf("胸部", "背部", "肩部", "手臂", "腿部", "核心"),
            RadarDimension.entries.map { it.labelZh },
        )
    }

    @Test
    fun setsMetricCountsSetsByBodyCategory() {
        val sessions = listOf(
            day(
                day = 101L,
                exercises = listOf(
                    exercise("body_chest", sets = 3),
                    exercise("body_waist", sets = 2),
                    exercise("body_upper_arms", sets = 4),
                ),
            ),
            day(day = 102L, exercises = listOf(exercise("body_cardio", sets = 5))),
        )
        val axes = RadarStatsLogic.axes(sessions, selection, RadarMetric.SETS, noMeasurements)
            .associateBy { it.dimension }

        assertEquals(3.0, axes.getValue(RadarDimension.CHEST).currentValue, 0.0)
        assertEquals(2.0, axes.getValue(RadarDimension.CORE).currentValue, 0.0)
        assertEquals(4.0, axes.getValue(RadarDimension.ARMS).currentValue, 0.0)
        assertEquals(0.0, axes.getValue(RadarDimension.LEGS).currentValue, 0.0)
        assertEquals(9.0, axes.values.sumOf { it.currentValue }, 0.0)
    }

    @Test
    fun volumeMetricUsesWeightTimesReps() {
        val sessions = listOf(day(day = 101L, exercises = listOf(exercise("body_chest", weightKg = 20.0, reps = 10, sets = 2))))
        val axes = RadarStatsLogic.axes(sessions, selection, RadarMetric.VOLUME, noMeasurements)
        assertEquals(400.0, axes.first { it.dimension == RadarDimension.CHEST }.currentValue, 0.0)
    }

    @Test
    fun durationMetricSumsExerciseDurationOnly() {
        val sessions = listOf(
            day(
                day = 101L,
                exercises = listOf(
                    exercise("body_chest", sets = 2, durationMillis = 120_000L),
                    exercise("body_back", sets = 2, durationMillis = 60_000L),
                ),
                cardio = listOf(cardio(day = 101L, millis = 900_000L)),
            ),
        )
        val axes = RadarStatsLogic.axes(sessions, selection, RadarMetric.DURATION, noMeasurements)
            .associateBy { it.dimension }

        assertEquals(120_000.0, axes.getValue(RadarDimension.CHEST).currentValue, 0.0)
        assertEquals(60_000.0, axes.getValue(RadarDimension.BACK).currentValue, 0.0)
        assertEquals(0.0, axes.getValue(RadarDimension.LEGS).currentValue, 0.0)
    }

    @Test
    fun periodsAreIsolatedAndNormalizedByGlobalMax() {
        val sessions = listOf(
            day(day = 101L, exercises = listOf(exercise("body_chest", sets = 3))),
            day(day = 97L, exercises = listOf(exercise("body_chest", sets = 1))),
        )
        val chest = RadarStatsLogic.axes(sessions, selection, RadarMetric.SETS, noMeasurements)
            .first { it.dimension == RadarDimension.CHEST }

        assertEquals(3.0, chest.currentValue, 0.0)
        assertEquals(1.0, chest.previousValue, 0.0)
        assertEquals(1f, chest.currentRatio, 0.0001f)
        assertEquals(1f / 3f, chest.previousRatio, 0.0001f)
    }

    @Test
    fun allTimeHasNoComparisonAndSharedScale() {
        val sessions = listOf(
            day(day = 101L, exercises = listOf(exercise("body_chest", sets = 6))),
            day(day = 102L, exercises = listOf(exercise("body_back", sets = 3))),
        )
        val today = LocalDate.of(2026, 11, 29)
        val range = RadarStatsLogic.rangeFor(StatsRange.ALL, today, sessions)
        assertNull(range.previous)

        val axes = RadarStatsLogic.axes(sessions, range, RadarMetric.SETS, noMeasurements)
            .associateBy { it.dimension }
        assertEquals(6.0, axes.getValue(RadarDimension.CHEST).currentValue, 0.0)
        assertEquals(3.0, axes.getValue(RadarDimension.BACK).currentValue, 0.0)
        assertEquals(0.0, axes.getValue(RadarDimension.BACK).previousValue, 0.0)
        assertEquals(1f, axes.getValue(RadarDimension.CHEST).currentRatio, 0.0001f)
        assertEquals(0.5f, axes.getValue(RadarDimension.BACK).currentRatio, 0.0001f)
    }

    @Test
    fun finiteRangesUseAdjacentPreviousPeriod() {
        val today = LocalDate.of(2026, 11, 29)
        val days7 = RadarStatsLogic.rangeFor(StatsRange.DAYS_7, today, emptyList())
        assertEquals(today.minusDays(6).toEpochDay(), days7.current.startEpochDay)
        assertEquals(today.toEpochDay(), days7.current.endEpochDay)
        assertEquals(today.minusDays(13).toEpochDay(), days7.previous!!.startEpochDay)
        assertEquals(today.minusDays(7).toEpochDay(), days7.previous.endEpochDay)

        val year = RadarStatsLogic.rangeFor(StatsRange.YEAR, today, emptyList())
        assertEquals(today.minusDays(364).toEpochDay(), year.current.startEpochDay)
        assertEquals(today.minusDays(729).toEpochDay(), year.previous!!.startEpochDay)
    }

    @Test
    fun summaryCountsStrengthOnly() {
        val sessions = listOf(
            day(
                day = 101L,
                exercises = listOf(exercise("body_chest", sets = 2, weightKg = 20.0, reps = 10, durationMillis = 120_000L)),
            ),
            day(day = 102L, exercises = emptyList(), cardio = listOf(cardio(day = 102L, millis = 900_000L))),
            day(day = 90L, exercises = listOf(exercise("body_chest", sets = 9))),
        )
        val summary = RadarStatsLogic.summarize(sessions, current, noMeasurements)

        assertEquals(1, summary.trainingCount)
        assertEquals(2, summary.setCount)
        assertEquals(400.0, summary.volumeKg, 0.0)
        assertEquals(120_000L, summary.durationMillis)
    }

    @Test
    fun zeroAxesCollapseToCenter() {
        val axes = RadarStatsLogic.axes(emptyList(), selection, RadarMetric.SETS, noMeasurements)
        assertTrue(axes.all { it.currentRatio == 0f && it.previousRatio == 0f })
    }

    @Test
    fun strengthDimensionMappingCoversKnownCategories() {
        assertEquals(RadarDimension.CHEST, RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_chest")))
        assertEquals(RadarDimension.BACK, RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_back")))
        assertEquals(RadarDimension.SHOULDERS, RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_shoulders")))
        assertEquals(RadarDimension.LEGS, RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_lower_legs")))
        assertEquals(RadarDimension.CORE, RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_waist")))
        assertNull("有氧动作不属于六维", RadarStatsLogic.strengthDimensionOf(exerciseEntity("body_cardio")))
        assertNull("未分类不算任何维度", RadarStatsLogic.strengthDimensionOf(exerciseEntity(null)))
    }

    @Test
    fun globalMaxNormalizesBothPeriods() {
        val axes = RadarStatsLogic.axes(durationSessions(), selection, RadarMetric.DURATION, noMeasurements)
            .associateBy { it.dimension }

        // 胸 100/120、背 150/200、手臂 50/0，全局最大值 200 是整个雷达图的 100%
        assertEquals(0.5f, axes.getValue(RadarDimension.CHEST).currentRatio, 0.0001f)
        assertEquals(0.6f, axes.getValue(RadarDimension.CHEST).previousRatio, 0.0001f)
        assertEquals(0.75f, axes.getValue(RadarDimension.BACK).currentRatio, 0.0001f)
        assertEquals(1f, axes.getValue(RadarDimension.BACK).previousRatio, 0.0001f)
        assertEquals(0.25f, axes.getValue(RadarDimension.ARMS).currentRatio, 0.0001f)
        assertEquals(0f, axes.getValue(RadarDimension.ARMS).previousRatio, 0f)
    }

    @Test
    fun equalValuesReachFullScale() {
        val sessions = listOf(
            day(day = 101L, exercises = listOf(exercise("body_chest", sets = 1, durationMillis = minutes(90)))),
            day(day = 97L, exercises = listOf(exercise("body_chest", sets = 1, durationMillis = minutes(90)))),
        )
        val chest = RadarStatsLogic.axes(sessions, selection, RadarMetric.DURATION, noMeasurements)
            .first { it.dimension == RadarDimension.CHEST }
        assertEquals(1f, chest.currentRatio, 0.0001f)
        assertEquals(1f, chest.previousRatio, 0.0001f)
    }

    @Test
    fun scalesUseGlobalMaxAcrossDimensions() {
        val sessions = listOf(
            day(day = 97L, exercises = listOf(exercise("body_chest", sets = 6))),
            day(day = 101L, exercises = listOf(exercise("body_back", sets = 4))),
        )
        val axes = RadarStatsLogic.axes(sessions, selection, RadarMetric.SETS, noMeasurements)
            .associateBy { it.dimension }

        // 全局最大 6 组：胸部本期 0/上期 6，背部本期 4/上期 0
        assertEquals(0f, axes.getValue(RadarDimension.CHEST).currentRatio, 0f)
        assertEquals(1f, axes.getValue(RadarDimension.CHEST).previousRatio, 0.0001f)
        assertEquals(4f / 6f, axes.getValue(RadarDimension.BACK).currentRatio, 0.0001f)
        assertEquals(0f, axes.getValue(RadarDimension.BACK).previousRatio, 0f)
        listOf(RadarDimension.SHOULDERS, RadarDimension.ARMS, RadarDimension.LEGS, RadarDimension.CORE)
            .forEach { dimension ->
                assertEquals(0f, axes.getValue(dimension).currentRatio, 0f)
                assertEquals(0f, axes.getValue(dimension).previousRatio, 0f)
            }
    }

    @Test
    fun normalizationKeepsRawValuesAndDimensionOrder() {
        val axes = RadarStatsLogic.axes(durationSessions(), selection, RadarMetric.DURATION, noMeasurements)

        assertEquals(
            listOf("胸部", "背部", "肩部", "手臂", "腿部", "核心"),
            axes.map { it.dimension.labelZh },
        )
        // 归一化只改比例，不改实际时长
        assertEquals(minutes(100).toDouble(), axes.first { it.dimension == RadarDimension.CHEST }.currentValue, 0.0)
        assertEquals(minutes(120).toDouble(), axes.first { it.dimension == RadarDimension.CHEST }.previousValue, 0.0)
        assertEquals(minutes(150).toDouble(), axes.first { it.dimension == RadarDimension.BACK }.currentValue, 0.0)
        axes.forEach { axis ->
            assertTrue(axis.currentRatio.isFinite() && axis.previousRatio.isFinite())
            assertTrue(axis.currentRatio in 0f..1f && axis.previousRatio in 0f..1f)
        }
    }

    private fun durationSessions(): List<SessionDetail> = listOf(
        day(
            day = 101L,
            exercises = listOf(
                exercise("body_chest", sets = 1, durationMillis = minutes(100)),
                exercise("body_back", sets = 1, durationMillis = minutes(150)),
                exercise("body_upper_arms", sets = 1, durationMillis = minutes(50)),
            ),
        ),
        day(
            day = 97L,
            exercises = listOf(
                exercise("body_chest", sets = 1, durationMillis = minutes(120)),
                exercise("body_back", sets = 1, durationMillis = minutes(200)),
            ),
        ),
    )

    private fun minutes(value: Int): Long = value * 60_000L

    private fun day(
        day: Long,
        exercises: List<SessionExercise>,
        cardio: List<CardioRecordEntity> = emptyList(),
    ) = SessionDetail(
        session = WorkoutSessionEntity(
            id = "session-$day-${exercises.size}-${cardio.size}",
            dateEpochDay = day,
            note = null,
            createdAt = 1L,
        ),
        exercises = exercises,
        cardioRecords = cardio,
    )

    private fun exerciseEntity(categoryId: String?): ExerciseEntity = ExerciseEntity(
        id = "ex-${categoryId ?: "none"}",
        name = "动作",
        bodyPart = "OTHER",
        equipmentType = "OTHER",
        weightMode = "WEIGHTED",
        isCustom = true,
        aliases = null,
        createdAt = 1L,
        bodyCategoryId = categoryId,
    )

    private fun exercise(
        categoryId: String,
        sets: Int,
        weightKg: Double = 20.0,
        reps: Int = 10,
        durationMillis: Long? = null,
    ): SessionExercise {
        val entity = exerciseEntity(categoryId)
        return SessionExercise(
            exercise = entity,
            sets = List(sets) { index ->
                WorkoutSetEntity(
                    id = "set-${entity.id}-$index",
                    sessionId = "pending",
                    exerciseId = entity.id,
                    exerciseOrder = 0,
                    setIndex = index + 1,
                    weightMode = "WEIGHTED",
                    weightKg = weightKg,
                    reps = reps,
                    note = null,
                )
            },
            durationMillis = durationMillis,
        )
    }

    private fun cardio(day: Long, millis: Long, id: String = "c1") = CardioRecordEntity(
        id = id,
        sessionId = "session-$day",
        exerciseId = "ex-run",
        exerciseNameSnapshot = "跑步",
        trackingTypeSnapshot = TrackingType.CARDIO_CONTINUOUS.storage,
        exerciseDraftId = "draft-$id",
        dateEpochDay = day,
        durationMillis = millis,
    )
}
