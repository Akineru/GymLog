package com.example.gymlog.data

/**
 * 数据集 29 条有氧动作的训练类型配置。
 *
 * 来源标记只用于说明与测试，不参与运行分发；运行分发只读取 [trackingType]。
 * USER_CONFIRMED 表示用户明确拍板；SUGGESTED 表示基于运动形态的分析建议，仍按最终方案采用，
 * 但不得在文档或界面中冒充用户确认。
 */
data class CardioTrackingEntry(
    val datasetId: String,
    val trackingType: TrackingType,
    val source: CardioClassificationSource,
)

enum class CardioClassificationSource {
    USER_CONFIRMED,
    SUGGESTED,
}

object CardioTrackingCatalog {
    private const val PREFIX = "ds_"

    val entries: List<CardioTrackingEntry> = listOf(
        // 用户明确拍板（2026-11-29：原五个 UNKNOWN 按运动形态定稿）
        CardioTrackingEntry("${PREFIX}2612", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.USER_CONFIRMED),
        // 熊爬：说明写「距离或时间」，连续爬行 → 持续
        CardioTrackingEntry("${PREFIX}3360", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.USER_CONFIRMED),
        // 半膝弯曲：原地重复屈膝，按次数 → 间歇
        CardioTrackingEntry("${PREFIX}3221", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.USER_CONFIRMED),
        // 摆动 360：原地转体摆臂，按次数 → 间歇
        CardioTrackingEntry("${PREFIX}3318", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.USER_CONFIRMED),
        // 步行高抬膝弓步：向前行进的步行类 → 持续
        CardioTrackingEntry("${PREFIX}3655", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.USER_CONFIRMED),
        // 健腹轮跑：健腹轮滚出拉回按次数，不是连续跑 → 间歇
        CardioTrackingEntry("${PREFIX}3637", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.USER_CONFIRMED),

        // 持续型：基于运动形态的建议，按最终方案采用
        CardioTrackingEntry("${PREFIX}0685", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}0684", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}2138", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}0798", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}2141", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3666", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}2311", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}2331", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3656", TrackingType.CARDIO_CONTINUOUS, CardioClassificationSource.SUGGESTED),

        // 间歇型：基于运动形态的建议，按最终方案采用
        CardioTrackingEntry("${PREFIX}1160", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}1201", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}0501", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}0630", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3224", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3220", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3219", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3222", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3223", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3361", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3636", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),

        // 2026-11-29 用户确认：这三条按间歇型记录（前后步 / 滑雪步 / 推至跑步）
        CardioTrackingEntry("${PREFIX}3672", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3671", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
        CardioTrackingEntry("${PREFIX}3638", TrackingType.CARDIO_INTERVAL, CardioClassificationSource.SUGGESTED),
    )

    val byId: Map<String, TrackingType> = entries.associate { it.datasetId to it.trackingType }

    fun typeForDatasetId(datasetId: String): TrackingType? = byId[datasetId]

    /**
     * 用户明确拍板保持 UNKNOWN 的动作，任何自动流程都不得改写。
     * 2026-11-29 五个原 UNKNOWN 已全部定稿为持续 / 间歇，当前为空集；
     * 保留这个属性是为了让「自动流程不得改写用户拍板分类」的规则有明确落点。
     */
    val protectedUnknownIds: Set<String> = entries
        .filter { it.source == CardioClassificationSource.USER_CONFIRMED && it.trackingType == TrackingType.CARDIO_UNKNOWN }
        .map { it.datasetId }
        .toSet()

    init {
        require(entries.size == 29) { "有氧分类配置必须是 29 条" }
        require(byId.size == entries.size) { "有氧分类配置存在重复 ID" }
        require(entries.none { it.trackingType == TrackingType.STRENGTH }) { "有氧动作不得配置为 STRENGTH" }
    }
}
