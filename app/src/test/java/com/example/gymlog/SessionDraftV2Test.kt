package com.example.gymlog

import com.example.gymlog.data.DraftCardioSnapshot
import com.example.gymlog.data.DraftExerciseSnapshot
import com.example.gymlog.data.DraftSetSnapshot
import com.example.gymlog.data.SessionDraftSnapshot
import com.example.gymlog.data.SessionDraftStore
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 草稿 v2：v1 迁移、力量/有氧/混合往返、整数米、损坏与冲突。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionDraftV2Test {
    @get:Rule
    val temp = TemporaryFolder()

    private fun store() = SessionDraftStore(temp.root)

    private fun v1File() = File(temp.root, SessionDraftStore.FILE_NAME)
    private fun v2File() = File(temp.root, SessionDraftStore.FILE_NAME_V2)

    private fun snapshot(
        key: String,
        exercises: List<DraftExerciseSnapshot>,
        savedAt: Long = 1_000L,
    ) = SessionDraftSnapshot(
        draftKey = key,
        sessionId = null,
        dateEpochDay = 20_000L,
        note = "",
        totalElapsedMillis = 60_000L,
        timerRunning = false,
        savedAtEpochMillis = savedAt,
        finishing = false,
        finishedDurationMillis = 0L,
        photoId = null,
        exercises = exercises,
    )

    private fun strength(
        id: String,
        exerciseId: String = "ex1",
        sortOrder: Int = 0,
        bodyCategoryId: String? = "body_chest",
        weight: String = "80",
    ) = DraftExerciseSnapshot(
        id = id,
        exerciseId = exerciseId,
        trackingType = TrackingType.STRENGTH.storage,
        startedAtMillis = 10L,
        completedAtMillis = null,
        durationMillis = 300_000L,
        sortOrder = sortOrder,
        bodyCategoryIdSnapshot = bodyCategoryId,
        sets = listOf(
            DraftSetSnapshot(
                id = "set-$id",
                mode = WeightMode.WEIGHTED,
                normalKgText = weight,
                extraKgText = "",
                repsText = "5",
                completed = true,
            ),
        ),
    )

    private fun cardio(
        id: String,
        sortOrder: Int,
        distanceMeters: Long? = 3_521L,
    ) = DraftExerciseSnapshot(
        id = id,
        exerciseId = "ds_2612",
        trackingType = TrackingType.CARDIO_CONTINUOUS.storage,
        startedAtMillis = 20L,
        completedAtMillis = null,
        durationMillis = 1_800_000L,
        sortOrder = sortOrder,
        bodyCategoryIdSnapshot = null,
        cardio = DraftCardioSnapshot(
            durationMillis = 1_800_000L,
            distanceMeters = distanceMeters,
            rounds = 8,
            repsPerRound = 20,
            note = "晚练",
        ),
        sets = emptyList(),
    )

    @Test
    fun v1MigratesWithDefaults() {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"old","sessionId":null,"dateEpochDay":20000,
             "note":"","totalElapsedMillis":1000,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[
               {"id":"a","exerciseId":"ex1","sets":[]},
               {"id":"b","exerciseId":"ds_2612","trackingType":"CARDIO_CONTINUOUS",
                "durationMillis":600000,"sets":[]}]}
            """.trimIndent(),
        )

        val loaded = store().loadDetailed()
        assertNull(loaded.conflict)
        assertFalse(loaded.corruptV2)
        val draft = loaded.snapshot!!
        assertEquals("old", draft.draftKey)
        assertEquals(2, draft.exercises.size)

        val first = draft.exercises[0]
        assertEquals(0, first.sortOrder)
        assertEquals(TrackingType.STRENGTH.storage, first.trackingType)
        assertNull("旧草稿不得伪造分类快照", first.bodyCategoryIdSnapshot)
        assertNull(first.cardio)

        val second = draft.exercises[1]
        assertEquals(1, second.sortOrder)
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, second.trackingType)
        assertNull("v1 迁移后没有有氧录入值", second.cardio)
    }

    @Test
    fun strengthRoundTrip() = runTest {
        val s = store()
        s.save(snapshot("k1", listOf(strength("a", sortOrder = 0))))

        val loaded = s.load()!!
        val item = loaded.exercises.single()
        assertEquals("a", item.id)
        assertEquals("ex1", item.exerciseId)
        assertEquals(0, item.sortOrder)
        assertEquals("body_chest", item.bodyCategoryIdSnapshot)
        assertEquals(TrackingType.STRENGTH.storage, item.trackingType)
        assertEquals("80", item.sets.single().normalKgText)
        assertEquals(300_000L, item.durationMillis)
        // 写入的是 v2 文件，v1 不再生成
        assertTrue(v2File().exists())
        assertFalse("全新草稿不应产生 v1", v1File().exists())
    }

    @Test
    fun cardioRoundTripKeepsMeters() = runTest {
        val s = store()
        s.save(snapshot("k2", listOf(cardio("c1", sortOrder = 0))))

        val row = s.load()!!.exercises.single()
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, row.trackingType)
        val c = row.cardio!!
        assertEquals(1_800_000L, c.durationMillis)
        assertEquals(3_521L, c.distanceMeters)
        assertEquals(8, c.rounds)
        assertEquals(20, c.repsPerRound)
        assertEquals("晚练", c.note)
        // 落盘的必须是整数米
        assertTrue(v2File().readText().contains("\"distanceMeters\":3521"))
    }

    @Test
    fun cardioInputTextSurvivesSaveAndReload() = runTest {
        val s = store()
        s.save(
            snapshot(
                "text",
                listOf(
                    cardio("c1", sortOrder = 0).copy(
                        cardio = DraftCardioSnapshot(
                            durationMillis = 1_800_000L,
                            distanceMeters = 3_521L,
                            note = "晚练",
                            // 原文包含没填完的状态与非法精度，必须原样留住，不能反推成 3.521
                            distanceText = "3.5210",
                        ),
                    ),
                    DraftExerciseSnapshot(
                        id = "c2",
                        exerciseId = "ds_2612",
                        trackingType = TrackingType.CARDIO_INTERVAL.storage,
                        startedAtMillis = null,
                        completedAtMillis = null,
                        durationMillis = 600_000L,
                        sortOrder = 1,
                        bodyCategoryIdSnapshot = null,
                        cardio = DraftCardioSnapshot(
                            durationMillis = 600_000L,
                            distanceMeters = null,
                            rounds = null,
                            repsPerRound = null,
                            roundsText = "",
                            repsPerRoundText = "2.",
                        ),
                        sets = emptyList(),
                    ),
                ),
            ),
        )

        val loaded = s.load()!!.exercises
        val first = loaded.first { it.id == "c1" }.cardio!!
        assertEquals("3.5210", first.distanceText)
        assertEquals(3_521L, first.distanceMeters)
        assertEquals(1_800_000L, first.durationMillis)
        assertEquals("晚练", first.note)

        val second = loaded.first { it.id == "c2" }.cardio!!
        // 空字符串在草稿 JSON 里按「没有」存（"" → null），恢复时映射成空输入框
        assertNull(second.roundsText)
        assertEquals("2.", second.repsPerRoundText)
        assertNull(second.rounds)
        assertNull(second.repsPerRound)
        assertNull(second.distanceText)
        assertEquals(600_000L, second.durationMillis)
    }

    @Test
    fun completedFlagSurvivesDiskRoundTrip() = runTest {
        val s = store()
        s.save(
            snapshot(
                "done",
                listOf(
                    cardio("c1", sortOrder = 0).copy(
                        cardio = DraftCardioSnapshot(durationMillis = 600_000L, completed = true),
                    ),
                ),
            ),
        )

        assertEquals(true, s.load()!!.exercises.single().cardio?.completed)

        // 缺这个键（旧草稿）读回 null，交给映射层按未完成处理
        s.save(snapshot("legacy", listOf(cardio("c2", sortOrder = 0))))
        assertNull(s.load()!!.exercises.single().cardio?.completed)
    }

    @Test
    fun mixedSessionKeepsOrderAndInstances() = runTest {
        val s = store()
        s.save(
            snapshot(
                "mix",
                listOf(
                    strength("a", sortOrder = 0),
                    cardio("c1", sortOrder = 1),
                    strength("b", exerciseId = "ex1", sortOrder = 2, weight = "70"),
                ),
            ),
        )

        val loaded = s.load()!!
        assertEquals(listOf("a", "c1", "b"), loaded.exercises.map { it.id })
        assertEquals(listOf(0, 1, 2), loaded.exercises.map { it.sortOrder })
        // 同一动作两个实例仍各自独立
        val curls = loaded.exercises.filter { it.exerciseId == "ex1" }
        assertEquals(2, curls.size)
        assertEquals(setOf("a", "b"), curls.map { it.id }.toSet())
        assertNotNull(loaded.exercises.first { it.id == "c1" }.cardio)
    }

    @Test
    fun corruptV2FallsBackToV1WithoutDeleting() = runTest {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"old","sessionId":null,"dateEpochDay":20000,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"a","exerciseId":"ex1","sets":[]}]}
            """.trimIndent(),
        )
        v2File().writeText("{ this is not json")

        val s = store()
        val loaded = s.loadDetailed()
        assertTrue("应报告 v2 损坏", loaded.corruptV2)
        assertEquals("old", loaded.snapshot?.draftKey)
        assertTrue("损坏文件不得被删除", v2File().exists())

        // 正常写入时把损坏文件改名留档，而不是直接覆盖
        s.save(snapshot("old", listOf(strength("a"))))
        assertFalse(v2File().readText().startsWith("{ this"))
        assertTrue(File(temp.root, SessionDraftStore.FILE_NAME_V2_CORRUPT).exists())
    }

    @Test
    fun differentDraftsRequireChoice() = runTest {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"old","sessionId":null,"dateEpochDay":19999,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"a","exerciseId":"ex1","sets":[]}]}
            """.trimIndent(),
        )
        val s = store()
        s.save(snapshot("new", listOf(strength("b"))))

        val loaded = s.loadDetailed()
        val conflict = loaded.conflict
        assertNotNull(conflict)
        assertEquals("old", conflict!!.legacyV1.draftKey)
        assertEquals("new", conflict.currentV2.draftKey)
    }

    @Test
    fun keepV2DiscardsV1() = runTest {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"old","sessionId":null,"dateEpochDay":19999,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"a","exerciseId":"ex1","sets":[]}]}
            """.trimIndent(),
        )
        val s = store()
        s.save(snapshot("new", listOf(strength("b"))))

        val chosen = s.resolveConflict(keepV2 = true)
        assertEquals("new", chosen?.draftKey)
        assertFalse(v1File().exists())
        assertTrue(File(temp.root, SessionDraftStore.FILE_NAME_V1_DISCARDED).exists())
        assertEquals("new", s.load()!!.draftKey)
    }

    @Test
    fun keepV1RewritesAsV2() = runTest {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"old","sessionId":null,"dateEpochDay":19999,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"a","exerciseId":"ex1","sets":[]}]}
            """.trimIndent(),
        )
        val s = store()
        s.save(snapshot("new", listOf(strength("b"))))

        val chosen = s.resolveConflict(keepV2 = false)
        assertEquals("old", chosen?.draftKey)
        assertEquals("old", s.load()!!.draftKey)
        assertEquals(0, s.load()!!.exercises.single().sortOrder)
        assertFalse(v1File().exists())
    }

    @Test
    fun sameDraftArchivesV1AfterSave() = runTest {
        v1File().writeText(
            """
            {"schemaVersion":1,"draftKey":"same","sessionId":null,"dateEpochDay":19999,
             "note":"","totalElapsedMillis":0,"timerRunning":false,"savedAtEpochMillis":5,
             "finishing":false,"finishedDurationMillis":0,"photoId":null,
             "exercises":[{"id":"a","exerciseId":"ex1","sets":[]}]}
            """.trimIndent(),
        )
        val s = store()
        s.save(snapshot("same", listOf(strength("a"))))

        assertFalse("同一条草稿升级后 v1 应归档", v1File().exists())
        assertTrue(File(temp.root, SessionDraftStore.FILE_NAME_V1_ARCHIVED).exists())
        assertNull(s.loadDetailed().conflict)
    }
}
