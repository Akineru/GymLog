package com.example.gymlog.data

/**
 * 配重片模式的计算：总重 = 杆重 + 每侧片重 × 2（左右对称）。
 *
 * 只做纯算术，界面里的片子顺序按重量从大到小（大片的在内侧、靠近杆）。
 */
object PlateLogic {
    /** 健身房通用公制片。 */
    val PLATE_OPTIONS_KG = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25, 0.5)

    fun perSideKg(plates: List<Double>): Double = plates.sum()

    fun totalKg(barKg: Double, plates: List<Double>): Double = barKg + perSideKg(plates) * 2

    /** 加一片（每侧），保持从大到小排列，方便界面直接画。 */
    fun addPlate(plates: List<Double>, plateKg: Double): List<Double> =
        (plates + plateKg).sortedDescending()

    fun removePlate(plates: List<Double>, index: Int): List<Double> =
        plates.filterIndexed { i, _ -> i != index }

    fun countOf(plates: List<Double>, plateKg: Double): Int = plates.count { it == plateKg }

    fun totalText(barKg: Double, plates: List<Double>): String =
        WeightLogic.formatKg(totalKg(barKg, plates))

    /**
     * 从「总重量」反推杆，用在两个地方：
     * 1. 没有插片明细的老记录（25 → 26 之前保存的 PLATE 组，库里只有总重）；
     * 2. 首次切到配重片模式时，按用户已经填好的重量兜底，别把 60 kg 冲成空杆 20 kg。
     *
     * 总重正好等于某个杆型就用那个杆、片为空；对不上就落自定义杆并把总重填进去，
     * 这样 [PlateBar.kgOf] 算出来一定还是原来的总重，不会因为重新打开训练而静默改值。
     */
    fun barForTotal(totalKg: Double): Pair<PlateBar, Double> {
        val matched = PlateBar.matchKg(totalKg)
        return if (matched == null) PlateBar.CUSTOM to totalKg else matched to 0.0
    }

    /**
     * 每侧片子存成 `25,15,1.25` 这样的文本（`workout_sets.platePerSideText`）。
     *
     * 为一个展示用的明细引入 JSON 不值得：纯数字列表用逗号足够，解析也不会抛异常。
     */
    fun encodePerSide(plates: List<Double>): String =
        plates.joinToString(",") { WeightLogic.formatKg(it) }

    /** 解析 [encodePerSide] 的结果；空串、乱码、非正数一律忽略，不抛异常。 */
    fun decodePerSide(text: String?): List<Double> {
        if (text.isNullOrBlank()) return emptyList()
        return text.split(',')
            .mapNotNull { WeightLogic.parseKg(it) }
            .filter { it > 0.0 }
    }
}

/**
 * 杆的类型。短杆和 W 杆同为 10 kg，只有名字不同，所以草稿里存的是类型而不是重量，
 * 否则界面上两颗 10 kg 会同时点亮。
 */
enum class PlateBar(val labelZh: String, val kg: Double) {
    OLYMPIC("奥杆", 20.0),
    WOMEN("女杆", 15.0),
    W("W杆", 10.0),
    SHORT("短杆", 10.0),
    NONE("无杆", 0.0),
    CUSTOM("自定义", 0.0);

    companion object {
        val DEFAULT = OLYMPIC

        val OPTIONS = listOf(OLYMPIC, WOMEN, W, SHORT, NONE, CUSTOM)

        fun fromId(value: String?): PlateBar = fromIdOrNull(value) ?: DEFAULT

        /** 同 [fromId]，但认不出来时返回 null（数据库里的脏值不静默变成奥杆）。 */
        fun fromIdOrNull(value: String?): PlateBar? = entries.find { it.name == value }

        /** 按重量找杆型，找不到返回 null（调用方可以用自定义杆接住）。 */
        fun matchKg(kg: Double): PlateBar? =
            entries.firstOrNull { it.kg == kg && it != W && it != CUSTOM }

        /** 兼容没存类型的旧草稿：先按重量猜一个（同重量优先短杆）。 */
        fun fromKg(kg: Double): PlateBar = matchKg(kg) ?: DEFAULT

        /** 杆的实际重量：自定义杆读用户填的数，其它读档位。 */
        fun kgOf(bar: PlateBar, customKg: Double): Double =
            if (bar == CUSTOM) customKg else bar.kg
    }
}
