package com.example.gymlog.data

import java.time.LocalDate

/** 六维力量训练分布，一个维度对应一个身体部位分类。 */
enum class RadarDimension(val labelZh: String, val bodyCategoryIds: Set<String>) {
    CHEST("胸部", setOf("body_chest")),
    BACK("背部", setOf("body_back")),
    SHOULDERS("肩部", setOf("body_shoulders")),
    ARMS("手臂", setOf("body_upper_arms", "body_lower_arms", "body_legacy_arms")),
    LEGS("腿部", setOf("body_upper_legs", "body_lower_legs", "body_legacy_legs")),
    CORE("核心", setOf("body_waist")),
    ;
}

/** 雷达图可切换的统计口径。 */
enum class RadarMetric(val labelZh: String) {
    SETS("组数"),
    VOLUME("容量"),
    DURATION("时长"),
    ;
}

/** 统计页时间范围；days 为 null 表示所有时间（不比较上一期）。 */
enum class StatsRange(val labelZh: String, val days: Long?) {
    DAYS_7("近 7 天", 7L),
    DAYS_30("近 30 天", 30L),
    DAYS_90("近 90 天", 90L),
    YEAR("近一年", 365L),
    ALL("所有时间", null),
    ;
}

data class StatsPeriod(val startEpochDay: Long, val endEpochDay: Long)

data class StatsRangeSelection(
    val current: StatsPeriod,
    val previous: StatsPeriod?,
)

/** 一个维度在当前周期 / 上一周期的取值与归一化比例。 */
data class RadarAxis(
    val dimension: RadarDimension,
    val currentValue: Double,
    val previousValue: Double,
    val currentRatio: Float,
    val previousRatio: Float,
)

/** 顶部四个统计卡。时长只累计力量动作耗时，不含有氧与手动计时器。 */
data class StatsSummary(
    val trainingCount: Int,
    val setCount: Int,
    val volumeKg: Double,
    val durationMillis: Long,
)

/**
 * 六维力量训练分布与顶部统计卡的数据规则。
 *
 * - 只统计力量动作；有氧动作（body_cardio）和未分类动作不属于任何维度。
 * - 周期用 epochDay 闭区间，有限范围与紧邻的前一个等长区间比较；所有时间不比较。
 * - 容量口径与首页一致：自重/配重片按当天体重折算，见 [WeightLogic.effectiveKg]。
 */
object RadarStatsLogic {
    fun rangeFor(
        range: StatsRange,
        today: LocalDate,
        sessions: List<SessionDetail>,
    ): StatsRangeSelection {
        val todayEpoch = today.toEpochDay()
        val days = range.days ?: run {
            val start = sessions.minOfOrNull { it.session.dateEpochDay } ?: todayEpoch
            val end = maxOf(todayEpoch, sessions.maxOfOrNull { it.session.dateEpochDay } ?: todayEpoch)
            return StatsRangeSelection(StatsPeriod(start, end), null)
        }
        return StatsRangeSelection(
            current = StatsPeriod(todayEpoch - days + 1, todayEpoch),
            previous = StatsPeriod(todayEpoch - days * 2 + 1, todayEpoch - days),
        )
    }

    fun axes(
        sessions: List<SessionDetail>,
        selection: StatsRangeSelection,
        metric: RadarMetric,
        measurements: List<BodyMeasurementEntity>,
    ): List<RadarAxis> {
        val current = aggregate(sessions, selection.current, metric, measurements)
        val previous = selection.previous?.let { aggregate(sessions, it, metric, measurements) }.orEmpty()
        // 全图共用一个基准：本期与上期所有维度中的最大值（无上一期时只看本期），全为 0 时比例归 0
        val globalMax = (current.values + previous.values).maxOrNull() ?: 0.0
        return RadarDimension.entries.map { dimension ->
            val currentValue = current[dimension] ?: 0.0
            val previousValue = previous[dimension] ?: 0.0
            RadarAxis(
                dimension = dimension,
                currentValue = currentValue,
                previousValue = previousValue,
                currentRatio = ratio(currentValue, globalMax),
                previousRatio = ratio(previousValue, globalMax),
            )
        }
    }

    fun summarize(
        sessions: List<SessionDetail>,
        period: StatsPeriod,
        measurements: List<BodyMeasurementEntity>,
    ): StatsSummary {
        var trainingCount = 0
        var setCount = 0
        var volumeKg = 0.0
        var durationMillis = 0L
        for (detail in sessions) {
            val day = detail.session.dateEpochDay
            if (day < period.startEpochDay || day > period.endEpochDay) continue
            val strengthExercises = detail.exercises.filter { it.sets.isNotEmpty() }
            if (strengthExercises.isEmpty()) continue
            trainingCount += 1
            val bodyWeight = WeightLogic.bodyWeightKg(measurements, day)
            for (item in strengthExercises) {
                setCount += item.sets.size
                volumeKg += exerciseVolume(item.sets, bodyWeight)
                durationMillis += (item.durationMillis ?: 0L).coerceAtLeast(0L)
            }
        }
        return StatsSummary(trainingCount, setCount, volumeKg, durationMillis)
    }

    private fun aggregate(
        sessions: List<SessionDetail>,
        period: StatsPeriod,
        metric: RadarMetric,
        measurements: List<BodyMeasurementEntity>,
    ): Map<RadarDimension, Double> {
        val totals = HashMap<RadarDimension, Double>()
        for (detail in sessions) {
            val day = detail.session.dateEpochDay
            if (day < period.startEpochDay || day > period.endEpochDay) continue
            val bodyWeight = WeightLogic.bodyWeightKg(measurements, day)
            for (item in detail.exercises) {
                if (item.sets.isEmpty()) continue
                val dimension = strengthDimensionOf(item.exercise) ?: continue
                val value = when (metric) {
                    RadarMetric.SETS -> item.sets.size.toDouble()
                    RadarMetric.VOLUME -> exerciseVolume(item.sets, bodyWeight)
                    RadarMetric.DURATION -> (item.durationMillis ?: 0L).coerceAtLeast(0L).toDouble()
                }
                totals[dimension] = (totals[dimension] ?: 0.0) + value
            }
        }
        return totals
    }

    private fun exerciseVolume(sets: List<WorkoutSetEntity>, bodyWeightKg: Double): Double {
        return WeightLogic.totalVolume(
            sets.map { set ->
                WeightLogic.effectiveKg(
                    WeightMode.fromStorage(set.weightMode),
                    set.weightKg,
                    bodyWeightKg,
                ) to set.reps
            },
        )
    }

    private fun ratio(value: Double, scale: Double): Float {
        return if (scale <= 0.0) 0f else (value / scale).toFloat().coerceIn(0f, 1f)
    }

    /** 力量维度只看动作分类；有氧动作、未分类动作都不计入六维。 */
    fun strengthDimensionOf(exercise: ExerciseEntity): RadarDimension? {
        val categoryId = exercise.bodyCategoryId ?: return null
        return RadarDimension.entries.firstOrNull { categoryId in it.bodyCategoryIds }
    }
}
