package com.example.gymlog.ui.session

import com.example.gymlog.data.TrackingType
import java.math.BigDecimal

/**
 * 有氧录入值的解析、格式化与校验。
 *
 * 抽成纯函数是为了让规则能被单测直接钉住，不用起 Compose：
 * - 空白 = 没记录（null），不是 0；
 * - 0 与负数都是「填了个空值」，一律拒绝保存，绝不悄悄换成 null；
 * - 距离 UI 用 km，最多 3 位小数，存储与草稿一律整数米；
 * - 换算只用 [BigDecimal]，不经过 Double，超出 3 位小数直接拒绝、不做四舍五入或截断。
 */
internal object CardioInputLogic {
    /** 距离输入的解析结果：要区分「没填」「不是数字」「小数太多」「有效值」四种。 */
    sealed interface DistanceResult {
        data object Empty : DistanceResult

        data object NotNumber : DistanceResult

        data object TooPrecise : DistanceResult

        data class Meters(val value: Long) : DistanceResult
    }

    /** 距离输入（km）→ 解析结果。3.521 → 3521 米；3.5214 → [DistanceResult.TooPrecise]。 */
    fun parseDistance(text: String): DistanceResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return DistanceResult.Empty
        val value = trimmed.toBigDecimalOrNull() ?: return DistanceResult.NotNumber
        val meters = runCatching { value.movePointRight(3) }.getOrNull() ?: return DistanceResult.NotNumber
        // 缩放后还有小数位 = 超过 3 位有效小数（3.5210 这类尾零不算），拒绝而不是四舍五入
        if (meters.stripTrailingZeros().scale() > 0) return DistanceResult.TooPrecise
        val exact = runCatching { meters.longValueExact() }.getOrNull() ?: return DistanceResult.NotNumber
        return DistanceResult.Meters(exact)
    }

    /** 距离输入 → 整数米；空白、非法、精度超限都返回 null（0 会原样返回 0，交给 [validate] 拒绝）。 */
    fun parseDistanceMeters(text: String): Long? =
        (parseDistance(text) as? DistanceResult.Meters)?.value

    fun parseCount(text: String): Int? = text.trim().toIntOrNull()

    /**
     * 距离输入框允许的字符：数字、小数点、负号。
     *
     * 负号保留是有意的：负距离必须由校验明确拒绝并提示，不能靠「悄悄删掉负号」变成正数。
     */
    fun sanitizeDistanceInput(text: String): String =
        text.filter { it.isDigit() || it == '.' || it == '-' }

    // ---- 计时（添加后自动开始，可暂停 / 继续）----

    /** 格子与摘要里该显示的时长：已累计 + 本轮已走。停表时就是 durationMillis。 */
    fun displayedMillis(cardio: DraftCardioUi, nowElapsed: Long): Long {
        val base = cardio.durationMillis ?: 0L
        if (!cardio.timerRunning) return base
        val walked = (nowElapsed - cardio.timerStartedAtElapsed).coerceAtLeast(0L)
        return base + walked
    }

    /** 停表：本轮已走的时间并进 durationMillis，之后随时可以再 [resume]。 */
    fun settle(cardio: DraftCardioUi, nowElapsed: Long): DraftCardioUi =
        cardio.copy(
            durationMillis = displayedMillis(cardio, nowElapsed),
            timerRunning = false,
            timerStartedAtElapsed = 0L,
        )

    /** 从当前累计值继续计时。 */
    fun resume(cardio: DraftCardioUi, nowElapsed: Long): DraftCardioUi =
        cardio.copy(timerRunning = true, timerStartedAtElapsed = nowElapsed)

    /** 组数 / 次数的上下箭头：空值视为 0，减到 0 就停（不出现负数），
     * 不清空成空串——用户按了减号就是想看到数字在动。 */
    fun stepCount(text: String, delta: Int): String {
        val current = parseCount(text) ?: 0
        return (current + delta).coerceAtLeast(0).toString()
    }

    /** 距离的上下箭头按 0.5 公里走，空值视为 0，结果仍是「最多 3 位小数」的 km 文本。 */
    fun stepDistanceText(text: String, deltaMeters: Long): String {
        val current = parseDistanceMeters(text) ?: 0L
        return formatDistanceText((current + deltaMeters).coerceAtLeast(0L))
    }

    /** 时长格子统一补零：0 → "00:00"，1 秒 → "00:01"，1 小时 5 分 → "01:05:00"。 */
    fun formatDurationCell(millis: Long?): String {
        val totalSeconds = (millis ?: 0L).coerceAtLeast(0L) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%02d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    /** 3500 → "3.5"，5000 → "5"，3521 → "3.521"，null → ""。 */
    fun formatDistanceText(meters: Long?): String {
        if (meters == null) return ""
        return runCatching {
            BigDecimal.valueOf(meters).movePointLeft(3).stripTrailingZeros().toPlainString()
        }.getOrDefault("")
    }

    /**
     * 校验一条有氧录入值，返回给用户看的错误文案（不含动作名），合法返回 null。
     *
     * 字段可见性与模板一致：持续型只有距离，间歇型 / 未确认型只有组数与每组次数。
     */
    fun validate(cardio: DraftCardioUi, type: TrackingType): String? {
        // 力量实例没有有氧录入值，不参与有氧校验
        if (type == TrackingType.STRENGTH) return null
        val duration = cardio.durationMillis ?: 0L
        if (duration <= 0L) return DURATION_ERROR
        return when (type) {
            TrackingType.STRENGTH -> null
            TrackingType.CARDIO_CONTINUOUS -> validateDistance(cardio.distanceText)
            TrackingType.CARDIO_INTERVAL, TrackingType.CARDIO_UNKNOWN -> {
                validateCount(cardio.roundsText, ROUNDS_ERROR, ROUNDS_NOT_NUMBER)
                    ?: validateCount(cardio.repsPerRoundText, REPS_ERROR, REPS_NOT_NUMBER)
            }
        }
    }

    private fun validateDistance(text: String): String? {
        return when (val result = parseDistance(text)) {
            DistanceResult.Empty -> null
            DistanceResult.NotNumber -> DISTANCE_NOT_NUMBER
            // 3.5214 这类不接受「帮你四舍五入」，直接要求改输入
            DistanceResult.TooPrecise -> DISTANCE_PRECISION
            is DistanceResult.Meters -> if (result.value <= 0L) DISTANCE_ERROR else null
        }
    }

    private fun validateCount(text: String, rangeError: String, numberError: String): String? {
        if (text.isBlank()) return null
        val value = parseCount(text) ?: return numberError
        return if (value <= 0) rangeError else null
    }

    const val DURATION_ERROR = "请填写有氧时长（必须大于 0）"
    const val DISTANCE_ERROR = "距离必须大于 0，没有就留空"
    const val DISTANCE_NOT_NUMBER = "距离请填数字（单位公里）"
    const val DISTANCE_PRECISION = "距离最多 3 位小数，例如 3.521 公里"
    const val ROUNDS_ERROR = "组数必须大于 0，没有就留空"
    const val ROUNDS_NOT_NUMBER = "组数请填整数"
    const val REPS_ERROR = "每组次数必须大于 0，没有就留空"
    const val REPS_NOT_NUMBER = "每组次数请填整数"
}
