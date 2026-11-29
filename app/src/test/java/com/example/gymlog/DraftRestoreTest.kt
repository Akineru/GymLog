package com.example.gymlog

import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.DraftCardioSnapshot
import com.example.gymlog.data.DraftExerciseSnapshot
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import com.example.gymlog.ui.session.toDraftUi
import com.example.gymlog.ui.session.toSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 恢复规则：类型冻结、分类快照不伪造、有氧字段完整、整数米往返、重复实例独立。
 */
class DraftRestoreTest {
    private fun exercise(
        id: String,
        type: TrackingType = TrackingType.STRENGTH,
        bodyCategoryId: String? = "body_chest",
    ) = ExerciseEntity(
        id = id,
        name = "测试动作",
        bodyPart = BodyPart.CHEST.name,
        equipmentType = EquipmentType.FREE_WEIGHT.name,
        weightMode = WeightMode.WEIGHTED.name,
        isCustom = true,
        aliases = null,
        createdAt = 1L,
        trackingType = type.storage,
        bodyCategoryId = bodyCategoryId,
    )

    private fun snapshot(
        id: String,
        type: TrackingType,
        sortOrder: Int,
        bodyCategoryId: String? = null,
        cardio: DraftCardioSnapshot? = null,
    ) = DraftExerciseSnapshot(
        id = id,
        exerciseId = "ex",
        trackingType = type.storage,
        startedAtMillis = null,
        completedAtMillis = null,
        durationMillis = 600_000L,
        sets = emptyList(),
        sortOrder = sortOrder,
        bodyCategoryIdSnapshot = bodyCategoryId,
        cardio = cardio,
    )

    @Test
    fun restoredTypeIgnoresLibraryChanges() {
        // 添加时是间歇有氧，之后动作库改成力量
        val draft = snapshot("a", TrackingType.CARDIO_INTERVAL, sortOrder = 0)
        val ui = draft.toDraftUi(exercise("ex", type = TrackingType.STRENGTH))

        assertEquals(TrackingType.CARDIO_INTERVAL, ui.trackingType)
        assertNotNull("有氧实例应带上录入承载", ui.cardio)
    }

    @Test
    fun oldSnapshotKeepsNullCategory() {
        val draft = snapshot("a", TrackingType.STRENGTH, sortOrder = 0, bodyCategoryId = null)
        val ui = draft.toDraftUi(exercise("ex", bodyCategoryId = "body_chest"))

        assertNull("旧草稿没有分类快照，不得按当前分类补", ui.bodyCategoryIdSnapshot)
    }

    @Test
    fun savedCategorySnapshotIsRestored() {
        val draft = snapshot("a", TrackingType.STRENGTH, sortOrder = 0, bodyCategoryId = "body_back")
        val ui = draft.toDraftUi(exercise("ex", bodyCategoryId = "body_chest"))

        assertEquals("body_back", ui.bodyCategoryIdSnapshot)
    }

    @Test
    fun v1CardioHasNoEntryValues() {
        val draft = snapshot("a", TrackingType.CARDIO_CONTINUOUS, sortOrder = 0, cardio = null)
        val ui = draft.toDraftUi(exercise("ex"))

        assertEquals(600_000L, ui.cardio?.durationMillis)
        assertNull(ui.cardio?.distanceMeters)
        assertNull(ui.cardio?.rounds)
        assertNull(ui.cardio?.note)
    }

    @Test
    fun completedFlagSurvivesRoundTrip() {
        val stored = DraftCardioSnapshot(durationMillis = 600_000L, completed = true)
        val ui = snapshot("a", TrackingType.CARDIO_CONTINUOUS, 0, cardio = stored)
            .toDraftUi(exercise("ex"))
        assertEquals(true, ui.cardio?.completed)

        assertEquals(true, ui.toSnapshot(sortOrder = 0).cardio?.completed)

        // 旧草稿没有这个键：按未完成，不猜成已完成
        val legacy = DraftCardioSnapshot(durationMillis = 600_000L, completed = null)
        val legacyUi = snapshot("a", TrackingType.CARDIO_CONTINUOUS, 0, cardio = legacy)
            .toDraftUi(exercise("ex"))
        assertEquals(false, legacyUi.cardio?.completed)
    }

    @Test
    fun runningTimerIsSettledIntoSnapshotAndRestoredPaused() {
        val ui = snapshot("a", TrackingType.CARDIO_CONTINUOUS, 0, cardio = DraftCardioSnapshot(durationMillis = 0L))
            .toDraftUi(exercise("ex"))
        val running = ui.copy(
            cardio = ui.cardio!!.copy(timerRunning = true, timerStartedAtElapsed = 1_000L),
        )

        // 写草稿时把「还在走的这一段」结算进去，而不是只存 0
        val snap = running.toSnapshot(sortOrder = 0, nowElapsed = 46_000L)
        assertEquals(45_000L, snap.cardio?.durationMillis)

        // 恢复后一律暂停：不会跨进程继续走，值保持已累计的那一段
        val restored = snap.toDraftUi(exercise("ex"))
        assertEquals(false, restored.cardio?.timerRunning)
        assertEquals(45_000L, restored.cardio?.durationMillis)
    }

    @Test
    fun integerMetersSurviveUiRoundTrip() {
        val original = DraftCardioSnapshot(
            durationMillis = 1_800_000L,
            distanceMeters = 3_521L,
            rounds = 8,
            repsPerRound = 20,
            note = "晚练",
        )
        val ui = snapshot("a", TrackingType.CARDIO_CONTINUOUS, 0, cardio = original)
            .toDraftUi(exercise("ex"))
        val back = ui.toSnapshot(sortOrder = 3)

        assertEquals(3_521L, back.cardio?.distanceMeters)
        assertEquals(3, back.sortOrder)
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, back.trackingType)
    }

    @Test
    fun cardioInputTextIsRebuiltFromStoredNumbers() {
        val stored = DraftCardioSnapshot(
            durationMillis = 1_800_000L,
            distanceMeters = 5_250L,
            rounds = 8,
            repsPerRound = 20,
            note = null,
        )
        val ui = snapshot("a", TrackingType.CARDIO_CONTINUOUS, 0, cardio = stored)
            .toDraftUi(exercise("ex"))

        // 输入框原文由数值反推：5.25 公里、组数 8、每组 20 次
        assertEquals("5.25", ui.cardio?.distanceText)
        assertEquals("8", ui.cardio?.roundsText)
        assertEquals("20", ui.cardio?.repsPerRoundText)

        val back = ui.toSnapshot(sortOrder = 0)
        assertEquals(5_250L, back.cardio?.distanceMeters)
        assertEquals(8, back.cardio?.rounds)
        assertEquals(20, back.cardio?.repsPerRound)
    }

    @Test
    fun emptyCardioInputStaysEmptyAfterRoundTrip() {
        val ui = snapshot("a", TrackingType.CARDIO_INTERVAL, 0, cardio = DraftCardioSnapshot(durationMillis = 60_000L))
            .toDraftUi(exercise("ex"))
        assertEquals("", ui.cardio?.distanceText)
        assertEquals("", ui.cardio?.roundsText)
        assertEquals("", ui.cardio?.repsPerRoundText)

        val back = ui.toSnapshot(sortOrder = 0)
        assertNull(back.cardio?.distanceMeters)
        assertNull(back.cardio?.rounds)
        assertNull(back.cardio?.repsPerRound)
    }

    @Test
    fun missingOrBlankTextFallsBackToNumbers() {
        // 旧草稿没有原文键（null），按数值反推；数值也没有就是空输入框
        val derived = snapshot(
            "a",
            TrackingType.CARDIO_CONTINUOUS,
            0,
            cardio = DraftCardioSnapshot(durationMillis = 60_000L, distanceMeters = 3_521L),
        ).toDraftUi(exercise("ex"))
        assertEquals("3.521", derived.cardio?.distanceText)

        val blank = snapshot(
            "b",
            TrackingType.CARDIO_CONTINUOUS,
            0,
            cardio = DraftCardioSnapshot(durationMillis = 60_000L),
        ).toDraftUi(exercise("ex"))
        assertEquals("", blank.cardio?.distanceText)
    }

    @Test
    fun twoCardioInstancesOfSameExerciseKeepSeparateInputs() {
        val first = snapshot(
            "a",
            TrackingType.CARDIO_CONTINUOUS,
            0,
            cardio = DraftCardioSnapshot(
                durationMillis = 600_000L,
                distanceMeters = 2_000L,
                note = "热身",
                distanceText = "2",
            ),
        ).toDraftUi(exercise("ex", type = TrackingType.CARDIO_CONTINUOUS))
        val second = snapshot(
            "b",
            TrackingType.CARDIO_CONTINUOUS,
            1,
            cardio = DraftCardioSnapshot(
                durationMillis = 1_500_000L,
                distanceMeters = 5_000L,
                note = "主练",
                distanceText = "5",
            ),
        ).toDraftUi(exercise("ex", type = TrackingType.CARDIO_CONTINUOUS))

        assertEquals("a", first.id)
        assertEquals("b", second.id)
        assertEquals("2", first.cardio?.distanceText)
        assertEquals("5", second.cardio?.distanceText)
        assertEquals(2_000L, first.cardio?.distanceMeters)
        assertEquals(5_000L, second.cardio?.distanceMeters)
        assertEquals(600_000L, first.cardio?.durationMillis)
        assertEquals(1_500_000L, second.cardio?.durationMillis)
        assertEquals("热身", first.cardio?.note)
        assertEquals("主练", second.cardio?.note)

        // 各自回写快照也互不影响，顺序按 sortOrder 保留
        assertEquals(2_000L, first.toSnapshot(0).cardio?.distanceMeters)
        assertEquals(5_000L, second.toSnapshot(1).cardio?.distanceMeters)
        assertEquals(1, second.toSnapshot(1).sortOrder)
    }

    @Test
    fun frozenTypeSurvivesEditingLibraryType() {
        // 添加时按「间歇有氧」冻结；之后动作库改成力量，快照与恢复都不跟着变
        val ui = snapshot("a", TrackingType.STRENGTH, 0).toDraftUi(exercise("ex"))
        val retyped = ui.copy(trackingType = TrackingType.CARDIO_INTERVAL)
        assertEquals(
            TrackingType.CARDIO_INTERVAL.storage,
            retyped.toSnapshot(0).trackingType,
        )
        assertEquals(
            TrackingType.CARDIO_INTERVAL,
            snapshot("a", TrackingType.CARDIO_INTERVAL, 0)
                .toDraftUi(exercise("ex", type = TrackingType.STRENGTH))
                .trackingType,
        )
    }

    @Test
    fun duplicateInstancesStayIndependent() {
        val first = snapshot("a", TrackingType.STRENGTH, 0).toDraftUi(exercise("ex"))
        val second = snapshot("b", TrackingType.STRENGTH, 1).toDraftUi(exercise("ex"))

        assertEquals("a", first.id)
        assertEquals("b", second.id)
        assertEquals(0, first.toSnapshot(0).sortOrder)
        assertEquals(1, second.toSnapshot(1).sortOrder)
    }
}
