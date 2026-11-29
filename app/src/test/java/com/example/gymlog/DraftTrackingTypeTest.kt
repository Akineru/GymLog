package com.example.gymlog

import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.SessionDraftStore
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import com.example.gymlog.ui.session.DraftExerciseUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DraftTrackingTypeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun exercise(type: TrackingType) = ExerciseEntity(
        id = "x",
        name = "测试动作",
        bodyPart = "OTHER",
        equipmentType = "FREE_WEIGHT",
        weightMode = WeightMode.WEIGHTED.name,
        isCustom = true,
        aliases = null,
        createdAt = 1L,
        trackingType = type.storage,
    )

    @Test
    fun addedInstanceKeepsTypeWhenLibraryTypeChanges() {
        val draft = DraftExerciseUi(
            id = "instance-1",
            exercise = exercise(TrackingType.CARDIO_INTERVAL),
            trackingType = TrackingType.CARDIO_INTERVAL,
            sets = emptyList(),
        )
        val changed = draft.copy(exercise = exercise(TrackingType.STRENGTH))
        assertEquals(TrackingType.CARDIO_INTERVAL, changed.trackingType)
    }

    @Test
    fun draftRoundTripKeepsTypeAndOldDraftDefaultsToStrength() = kotlinx.coroutines.test.runTest {
        val store = SessionDraftStore(temp.root)
        val snapshot = com.example.gymlog.data.SessionDraftSnapshot(
            draftKey = "draft-1",
            sessionId = null,
            dateEpochDay = 0L,
            note = "",
            totalElapsedMillis = 0L,
            timerRunning = false,
            savedAtEpochMillis = 1L,
            finishing = false,
            finishedDurationMillis = 0L,
            photoId = null,
            exercises = listOf(
                com.example.gymlog.data.DraftExerciseSnapshot(
                    id = "instance-1",
                    exerciseId = "x",
                    trackingType = TrackingType.CARDIO_UNKNOWN.storage,
                    startedAtMillis = null,
                    completedAtMillis = null,
                    durationMillis = null,
                    sets = emptyList(),
                ),
            ),
        )
        store.save(snapshot)
        val loaded = store.load()!!
        assertEquals(TrackingType.CARDIO_UNKNOWN.storage, loaded.exercises.single().trackingType)

        // 换成只有 v1 文件的场景：v2 优先，所以先把上一轮的 v2 清掉再验旧草稿默认值
        store.clear()
        val old = java.io.File(temp.root, SessionDraftStore.FILE_NAME)
        old.writeText(
            """
            {"schemaVersion":1,"draftKey":"draft-old","sessionId":null,"dateEpochDay":0,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":1,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"old-1","exerciseId":"x","sets":[]}]}
            """.trimIndent(),
        )
        val legacy = store.load()!!
        assertEquals(TrackingType.STRENGTH.storage, legacy.exercises.single().trackingType)
    }
}
