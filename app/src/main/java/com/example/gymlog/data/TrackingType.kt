package com.example.gymlog.data

/**
 * 动作的训练类型：决定「添加动作」后使用哪一套记录模板。
 *
 * 与 [WeightMode]、`bodyCategoryId`、`equipmentCategoryId` 完全独立：
 * 类型不从重量模式或身体分类推断，旧数据缺键一律按 [STRENGTH] 处理。
 */
enum class TrackingType(val storage: String, val labelZh: String) {
    STRENGTH("STRENGTH", "力量"),
    CARDIO_CONTINUOUS("CARDIO_CONTINUOUS", "持续有氧"),
    CARDIO_INTERVAL("CARDIO_INTERVAL", "间歇有氧"),
    CARDIO_UNKNOWN("CARDIO_UNKNOWN", "未确认有氧"),
    ;

    companion object {
        const val DEFAULT_STORAGE = "STRENGTH"

        fun fromStorage(value: String?): TrackingType =
            entries.firstOrNull { it.storage == value } ?: STRENGTH
    }
}

/** 记录模板：由动作类型单点分发，力量模板保持原样，有氧模板后续阶段实现。 */
enum class RecordTemplate {
    STRENGTH,
    CARDIO_CONTINUOUS,
    CARDIO_INTERVAL,
    CARDIO_UNKNOWN,
    ;

    companion object {
        fun forTrackingType(type: TrackingType): RecordTemplate = when (type) {
            TrackingType.STRENGTH -> STRENGTH
            TrackingType.CARDIO_CONTINUOUS -> CARDIO_CONTINUOUS
            TrackingType.CARDIO_INTERVAL -> CARDIO_INTERVAL
            TrackingType.CARDIO_UNKNOWN -> CARDIO_UNKNOWN
        }
    }
}
