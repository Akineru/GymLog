package com.example.gymlog

import com.example.gymlog.data.DraftExerciseSnapshot
import com.example.gymlog.data.DraftSetSnapshot
import com.example.gymlog.data.PlateBar
import com.example.gymlog.data.SessionDraftSnapshot
import com.example.gymlog.data.SessionDraftStore
import com.example.gymlog.data.WeightMode
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionDraftStoreTest {
    @Test
    fun roundTripPreservesDraftContent() = runTest {
        val dir = Files.createTempDirectory("gymlog-draft").toFile()
        val store = SessionDraftStore(dir)
        val snapshot = SessionDraftSnapshot(
            draftKey = "new-1",
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "练腿",
            totalElapsedMillis = 123_000L,
            timerRunning = true,
            savedAtEpochMillis = 456_000L,
            finishing = false,
            finishedDurationMillis = 0L,
            photoId = "photo-1",
            exercises = listOf(
                DraftExerciseSnapshot(
                    id = "draft-exercise",
                    exerciseId = "squat",
                    startedAtMillis = 1_000L,
                    completedAtMillis = 2_000L,
                    durationMillis = 1_000L,
                    sets = listOf(
                        DraftSetSnapshot(
                            id = "set-1",
                            mode = WeightMode.BODYWEIGHT_PLUS,
                            normalKgText = "",
                            extraKgText = "20",
                            repsText = "8",
                            completed = true,
                        ),
                    ),
                ),
            ),
        )

        store.save(snapshot)
        val restored = store.load()

        assertEquals(snapshot, restored)
        assertTrue(store.load()?.exercises?.single()?.sets?.single()?.completed == true)
    }

    @Test
    fun clearRemovesSnapshot() = runTest {
        val dir = Files.createTempDirectory("gymlog-draft").toFile()
        val store = SessionDraftStore(dir)
        store.save(
            SessionDraftSnapshot(
                draftKey = "new-1",
                sessionId = null,
                dateEpochDay = 1L,
                note = "",
                totalElapsedMillis = 0L,
                timerRunning = false,
                savedAtEpochMillis = 0L,
                finishing = false,
                finishedDurationMillis = 0L,
                photoId = null,
                exercises = emptyList(),
            ),
        )
        assertNotNull(store.load())
        store.clear()
        assertNull(store.load())
        assertNull(SessionDraftStore(dir).load())
    }

    /** 配重片：杆 + 每侧片子 + 自定义杆重都要能存进草稿再原样读回来。 */
    @Test
    fun roundTripKeepsPlateConfig() = runTest {
        val dir = Files.createTempDirectory("gymlog-draft").toFile()
        val store = SessionDraftStore(dir)
        val sets = listOf(
            DraftSetSnapshot(
                id = "set-plate-w",
                mode = WeightMode.PLATE,
                normalKgText = "60",
                extraKgText = "",
                repsText = "8",
                completed = true,
                plateBarId = PlateBar.W.name,
                plateBarCustomKg = 0.0,
                platePerSideKg = listOf(25.0, 2.5, 0.5),
            ),
            DraftSetSnapshot(
                id = "set-plate-custom",
                mode = WeightMode.PLATE,
                normalKgText = "107.5",
                extraKgText = "",
                repsText = "5",
                completed = false,
                plateBarId = PlateBar.CUSTOM.name,
                plateBarCustomKg = 22.5,
                platePerSideKg = listOf(25.0, 15.0, 2.5),
            ),
        )
        store.save(
            SessionDraftSnapshot(
                draftKey = "draft-plate",
                sessionId = null,
                dateEpochDay = 20_000L,
                note = "",
                totalElapsedMillis = 60_000L,
                timerRunning = false,
                savedAtEpochMillis = 1L,
                finishing = false,
                finishedDurationMillis = 0L,
                photoId = null,
                exercises = listOf(
                    DraftExerciseSnapshot(
                        id = "ex-1",
                        exerciseId = "barbell_squat",
                        startedAtMillis = null,
                        completedAtMillis = null,
                        durationMillis = null,
                        sets = sets,
                    ),
                ),
            ),
        )

        val restored = store.load()?.exercises?.single()?.sets.orEmpty()
        assertEquals(2, restored.size)
        assertEquals(sets, restored)
    }

    /** 1.6.4 及更早的草稿里没有配重片字段：必须照旧读出来，且不能被误判成配重片模式。 */
    @Test
    fun legacyDraftWithoutPlateFieldsStillLoads() = runTest {
        val dir = Files.createTempDirectory("gymlog-draft").toFile()
        writeRawDraft(
            dir,
            """
            {
              "schemaVersion": 1,
              "draftKey": "legacy",
              "dateEpochDay": 20000,
              "note": "",
              "totalElapsedMillis": 0,
              "timerRunning": false,
              "savedAtEpochMillis": 0,
              "finishing": false,
              "finishedDurationMillis": 0,
              "exercises": [
                {
                  "id": "ex-1",
                  "exerciseId": "barbell_squat",
                  "sets": [
                    {
                      "id": "set-1",
                      "mode": "WEIGHTED",
                      "normalKgText": "60",
                      "extraKgText": "",
                      "repsText": "5",
                      "completed": true
                    }
                  ]
                }
              ]
            }
            """.trimIndent(),
        )

        val set = SessionDraftStore(dir).load()?.exercises?.single()?.sets?.single()
        assertNotNull(set)
        assertEquals(WeightMode.WEIGHTED, set!!.mode)
        assertEquals("60", set.normalKgText)
        assertEquals(PlateBar.DEFAULT.name, set.plateBarId)
        assertEquals(0.0, set.plateBarCustomKg, 0.0)
        assertTrue(set.platePerSideKg.isEmpty())
    }

    /** 只存了杆重的过渡版草稿：按重量回溯杆型，重量对不上就落自定义杆，总重不能变。 */
    @Test
    fun intermediateDraftWithBarWeightOnlyIsMigrated() = runTest {
        val dir = Files.createTempDirectory("gymlog-draft").toFile()
        writeRawDraft(dir, rawDraftWithPlateBarKg(barKg = 10.0))
        val ten = SessionDraftStore(dir).load()?.exercises?.single()?.sets?.single()
        assertEquals(PlateBar.SHORT.name, ten?.plateBarId)
        assertEquals(0.0, ten?.plateBarCustomKg ?: -1.0, 0.0)
        assertEquals(10.0, PlateBar.kgOf(PlateBar.fromId(ten?.plateBarId), ten?.plateBarCustomKg ?: 0.0), 0.0)

        val customDir = Files.createTempDirectory("gymlog-draft").toFile()
        writeRawDraft(customDir, rawDraftWithPlateBarKg(barKg = 22.5))
        val custom = SessionDraftStore(customDir).load()?.exercises?.single()?.sets?.single()
        assertEquals(PlateBar.CUSTOM.name, custom?.plateBarId)
        assertEquals(22.5, custom?.plateBarCustomKg ?: -1.0, 0.0)
        assertEquals(22.5, PlateBar.kgOf(PlateBar.fromId(custom?.plateBarId), custom?.plateBarCustomKg ?: 0.0), 0.0)
    }

    private fun rawDraftWithPlateBarKg(barKg: Double): String {
        return """
        {
          "schemaVersion": 1,
          "draftKey": "intermediate",
          "dateEpochDay": 20000,
          "note": "",
          "totalElapsedMillis": 0,
          "timerRunning": false,
          "savedAtEpochMillis": 0,
          "finishing": false,
          "finishedDurationMillis": 0,
          "exercises": [
            {
              "id": "ex-1",
              "exerciseId": "barbell_squat",
              "sets": [
                {
                  "id": "set-1",
                  "mode": "PLATE",
                  "normalKgText": "$barKg",
                  "extraKgText": "",
                  "repsText": "5",
                  "completed": true,
                  "plateBarKg": $barKg,
                  "platePerSideKg": []
                }
              ]
            }
          ]
        }
        """.trimIndent()
    }

    private fun writeRawDraft(dir: java.io.File, json: String) {
        dir.mkdirs()
        java.io.File(dir, SessionDraftStore.FILE_NAME).writeText(json, Charsets.UTF_8)
    }
}
