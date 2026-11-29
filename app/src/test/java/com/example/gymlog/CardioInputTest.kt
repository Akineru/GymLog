package com.example.gymlog

import com.example.gymlog.data.TrackingType
import com.example.gymlog.ui.session.CardioInputLogic
import com.example.gymlog.ui.session.DraftCardioUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 有氧录入值的解析与校验：空白 = 没记录，0 / 负数 = 填了个空值（拒绝），绝不互相顶替。
 */
class CardioInputTest {
    private fun continuous(
        duration: Long? = 600_000L,
        distanceText: String = "",
    ) = DraftCardioUi(durationMillis = duration, distanceText = distanceText)

    private fun interval(
        duration: Long? = 600_000L,
        roundsText: String = "",
        repsText: String = "",
    ) = DraftCardioUi(
        durationMillis = duration,
        roundsText = roundsText,
        repsPerRoundText = repsText,
    )

    @Test
    fun durationMustBePositive() {
        listOf(null, 0L, -1L, -600_000L).forEach { value ->
            assertEquals(
                "时长 $value 应被拒绝",
                CardioInputLogic.DURATION_ERROR,
                CardioInputLogic.validate(continuous(duration = value), TrackingType.CARDIO_CONTINUOUS),
            )
        }
        assertNull(CardioInputLogic.validate(continuous(duration = 1L), TrackingType.CARDIO_CONTINUOUS))
    }

    @Test
    fun blankDistanceIsFineButZeroAndNegativeAreNot() {
        assertNull(CardioInputLogic.validate(continuous(distanceText = ""), TrackingType.CARDIO_CONTINUOUS))
        assertEquals(
            CardioInputLogic.DISTANCE_ERROR,
            CardioInputLogic.validate(continuous(distanceText = "0"), TrackingType.CARDIO_CONTINUOUS),
        )
        assertEquals(
            CardioInputLogic.DISTANCE_ERROR,
            CardioInputLogic.validate(continuous(distanceText = "0.000"), TrackingType.CARDIO_CONTINUOUS),
        )
        assertEquals(
            CardioInputLogic.DISTANCE_ERROR,
            CardioInputLogic.validate(continuous(distanceText = "-1"), TrackingType.CARDIO_CONTINUOUS),
        )
        assertEquals(
            CardioInputLogic.DISTANCE_NOT_NUMBER,
            CardioInputLogic.validate(continuous(distanceText = "abc"), TrackingType.CARDIO_CONTINUOUS),
        )
        assertNull(CardioInputLogic.validate(continuous(distanceText = "5.25"), TrackingType.CARDIO_CONTINUOUS))
    }

    @Test
    fun blankRoundsAndRepsAreFineButZeroAndNegativeAreNot() {
        assertNull(CardioInputLogic.validate(interval(), TrackingType.CARDIO_INTERVAL))
        assertEquals(
            CardioInputLogic.ROUNDS_ERROR,
            CardioInputLogic.validate(interval(roundsText = "0"), TrackingType.CARDIO_INTERVAL),
        )
        assertEquals(
            CardioInputLogic.ROUNDS_ERROR,
            CardioInputLogic.validate(interval(roundsText = "-3"), TrackingType.CARDIO_INTERVAL),
        )
        assertEquals(
            CardioInputLogic.ROUNDS_NOT_NUMBER,
            CardioInputLogic.validate(interval(roundsText = "1.5"), TrackingType.CARDIO_INTERVAL),
        )
        assertEquals(
            CardioInputLogic.REPS_ERROR,
            CardioInputLogic.validate(interval(repsText = "0"), TrackingType.CARDIO_INTERVAL),
        )
        assertEquals(
            CardioInputLogic.REPS_ERROR,
            CardioInputLogic.validate(interval(repsText = "-10"), TrackingType.CARDIO_UNKNOWN),
        )
        assertEquals(
            CardioInputLogic.REPS_NOT_NUMBER,
            CardioInputLogic.validate(interval(repsText = "十"), TrackingType.CARDIO_UNKNOWN),
        )
        assertNull(CardioInputLogic.validate(interval(roundsText = "8", repsText = "20"), TrackingType.CARDIO_INTERVAL))
    }

    @Test
    fun fieldsHiddenByTemplateAreIgnored() {
        // 持续型不显示组数，残留文本不影响校验；间歇型同理不看距离
        assertNull(
            CardioInputLogic.validate(
                DraftCardioUi(durationMillis = 60_000L, roundsText = "0", repsPerRoundText = "0"),
                TrackingType.CARDIO_CONTINUOUS,
            ),
        )
        assertNull(
            CardioInputLogic.validate(
                DraftCardioUi(durationMillis = 60_000L, distanceText = "0"),
                TrackingType.CARDIO_INTERVAL,
            ),
        )
    }

    @Test
    fun zeroIsKeptAsZeroNotConvertedToNull() {
        assertEquals(0L, CardioInputLogic.parseDistanceMeters("0") ?: -1L)
        assertEquals(0, CardioInputLogic.parseCount("0") ?: -1)
        assertNull(CardioInputLogic.parseDistanceMeters(""))
        assertNull(CardioInputLogic.parseCount(""))
    }

    @Test
    fun distanceConvertsBetweenKmTextAndMeters() {
        assertEquals(5_250L, CardioInputLogic.parseDistanceMeters("5.25") ?: -1L)
        assertEquals(5_250L, CardioInputLogic.parseDistanceMeters(" 5.25 ") ?: -1L)
        assertEquals(5_000L, CardioInputLogic.parseDistanceMeters("5") ?: -1L)
        assertEquals(1L, CardioInputLogic.parseDistanceMeters("0.001") ?: -1L)
        assertEquals("5.25", CardioInputLogic.formatDistanceText(5_250L))
        assertEquals("5", CardioInputLogic.formatDistanceText(5_000L))
        assertEquals("0", CardioInputLogic.formatDistanceText(0L))
        assertEquals("", CardioInputLogic.formatDistanceText(null))
        assertEquals(3_521L, CardioInputLogic.parseDistanceMeters(CardioInputLogic.formatDistanceText(3_521L)) ?: -1L)
    }

    @Test
    fun threeDecimalsAreExactAndMoreAreRejected() {
        // 3.521 公里必须精确等于 3521 米
        assertEquals(3_521L, CardioInputLogic.parseDistanceMeters("3.521") ?: -1L)
        assertEquals(1_000L, CardioInputLogic.parseDistanceMeters("1.000") ?: -1L)
        assertEquals(3_521L, CardioInputLogic.parseDistanceMeters("3.5210") ?: -1L)

        // 第 4 位有效小数一律拒绝：不四舍五入成 3521，也不截断成 3521
        listOf("3.5214", "3.5219", "0.0005", "1.2345").forEach { text ->
            assertEquals(text, CardioInputLogic.DistanceResult.TooPrecise, CardioInputLogic.parseDistance(text))
            assertNull(text, CardioInputLogic.parseDistanceMeters(text))
            assertEquals(
                CardioInputLogic.DISTANCE_PRECISION,
                CardioInputLogic.validate(
                    DraftCardioUi(durationMillis = 60_000L, distanceText = text),
                    TrackingType.CARDIO_CONTINUOUS,
                ),
            )
        }
    }

    @Test
    fun distanceInputOnlyAcceptsDigitsDotAndMinus() {
        assertEquals("3.521", CardioInputLogic.sanitizeDistanceInput("3.521"))
        assertEquals("3.5", CardioInputLogic.sanitizeDistanceInput("3a.5b公里"))
        // 负号必须保留，才能被校验拒绝，而不是被悄悄删成正数
        assertEquals("-1", CardioInputLogic.sanitizeDistanceInput("-1"))
        assertEquals(
            CardioInputLogic.DISTANCE_ERROR,
            CardioInputLogic.validate(
                DraftCardioUi(
                    durationMillis = 60_000L,
                    distanceText = CardioInputLogic.sanitizeDistanceInput("-1"),
                ),
                TrackingType.CARDIO_CONTINUOUS,
            ),
        )
    }

    @Test
    fun unfinishedDistanceTextKeepsItsValueUntilCompleted() {
        // "3." 是没填完的中间状态：先按 3 公里解析，原文会在草稿里保留
        assertEquals(3_000L, CardioInputLogic.parseDistanceMeters("3.") ?: -1L)
        assertEquals(3_000L, CardioInputLogic.parseDistanceMeters("3.0") ?: -1L)
        assertEquals(CardioInputLogic.DistanceResult.Empty, CardioInputLogic.parseDistance(""))
        assertEquals(CardioInputLogic.DistanceResult.NotNumber, CardioInputLogic.parseDistance("."))
    }

    @Test
    fun strengthTemplateNeedsNoCardioFields() {
        assertNull(CardioInputLogic.validate(DraftCardioUi(), TrackingType.STRENGTH))
    }

    @Test
    fun messagesAreHumanReadable() {
        listOf(
            CardioInputLogic.DURATION_ERROR,
            CardioInputLogic.DISTANCE_ERROR,
            CardioInputLogic.ROUNDS_ERROR,
            CardioInputLogic.REPS_ERROR,
        ).forEach { assertNotNull(it) }
    }

    // ---- 计时：添加后自动开始，可暂停 / 继续 ----

    @Test
    fun runningTimerCountsUpFromAccumulatedValue() {
        val running = DraftCardioUi(timerRunning = true, timerStartedAtElapsed = 1_000L)
        assertEquals(0L, CardioInputLogic.displayedMillis(running, 1_000L))
        assertEquals(30_000L, CardioInputLogic.displayedMillis(running, 31_000L))

        // 已经有累计值时从它继续往上加，不是从 0 重新算
        val resumed = DraftCardioUi(
            durationMillis = 60_000L,
            timerRunning = true,
            timerStartedAtElapsed = 10_000L,
        )
        assertEquals(75_000L, CardioInputLogic.displayedMillis(resumed, 25_000L))
    }

    @Test
    fun pausedTimerStopsCountingAndKeepsValue() {
        val running = DraftCardioUi(timerRunning = true, timerStartedAtElapsed = 1_000L)
        val paused = CardioInputLogic.settle(running, 61_000L)

        assertEquals(60_000L, paused.durationMillis)
        assertFalse(paused.timerRunning)
        // 停表后时间再怎么走，显示值都不变
        assertEquals(60_000L, CardioInputLogic.displayedMillis(paused, 9_999_999L))
    }

    @Test
    fun resumeContinuesFromSettledValue() {
        val paused = DraftCardioUi(durationMillis = 60_000L)
        val resumed = CardioInputLogic.resume(paused, 5_000L)
        assertTrue(resumed.timerRunning)
        assertEquals(60_000L, CardioInputLogic.displayedMillis(resumed, 5_000L))
        assertEquals(90_000L, CardioInputLogic.displayedMillis(resumed, 35_000L))

        // 再停一次：两段累加，不丢前一段
        val again = CardioInputLogic.settle(resumed, 35_000L)
        assertEquals(90_000L, again.durationMillis)
    }

    @Test
    fun clockGoingBackwardsNeverProducesNegativeTime() {
        val running = DraftCardioUi(
            durationMillis = 10_000L,
            timerRunning = true,
            timerStartedAtElapsed = 50_000L,
        )
        assertEquals(10_000L, CardioInputLogic.displayedMillis(running, 1_000L))
    }

    @Test
    fun durationCellStartsAtZeroAndPads() {
        // 时间格始终有值：没开始就是 00:00，之后逐秒递增，全部补零
        assertEquals("00:00", CardioInputLogic.formatDurationCell(null))
        assertEquals("00:00", CardioInputLogic.formatDurationCell(0L))
        assertEquals("00:01", CardioInputLogic.formatDurationCell(1_000L))
        assertEquals("00:03", CardioInputLogic.formatDurationCell(3_000L))
        assertEquals("05:00", CardioInputLogic.formatDurationCell(300_000L))
        assertEquals("01:05:00", CardioInputLogic.formatDurationCell(3_900_000L))
    }

}
