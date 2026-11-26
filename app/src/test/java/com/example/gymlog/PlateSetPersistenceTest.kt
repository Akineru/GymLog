package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.GymLogDatabase
import com.example.gymlog.data.PlateBar
import com.example.gymlog.data.PlateLogic
import com.example.gymlog.data.SessionExerciseDraft
import com.example.gymlog.data.SessionSetDraft
import com.example.gymlog.data.WeightLogic
import com.example.gymlog.data.WeightMode
import com.example.gymlog.data.WorkoutRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 配重片明细的落库与回读：总重量仍然只有一份，明细单独存，且只对 PLATE 组生效。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlateSetPersistenceTest {
    private lateinit var db: GymLogDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, GymLogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WorkoutRepository(db.sessionDao(), db.exerciseDao(), db.bodyRecordDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun plateSetKeepsBarAndPerSidePlates() = runTest {
        val curl = exercise("curl")
        db.exerciseDao().insertIgnore(listOf(curl))

        val result = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = listOf(
                SessionExerciseDraft(
                    exercise = curl,
                    sets = listOf(
                        SessionSetDraft(
                            id = "set-plate",
                            mode = WeightMode.PLATE,
                            normalKgText = "75",
                            extraKgText = "",
                            repsText = "10",
                            plateBarId = PlateBar.CUSTOM.name,
                            plateBarCustomKg = 22.5,
                            platePerSideKg = listOf(25.0, 1.25),
                        ),
                    ),
                ),
            ),
        )
        assertTrue(result.isSuccess)

        val stored = db.backupDao().allSets().single()
        assertEquals(WeightMode.PLATE.name, stored.weightMode)
        // 总重量仍只有一份：杆 22.5 + 每侧 26.25 × 2
        assertEquals(75.0, stored.weightKg!!, 0.0)
        assertEquals(PlateBar.CUSTOM.name, stored.plateBarId)
        assertEquals(22.5, stored.plateBarCustomKg!!, 0.0)
        assertEquals(listOf(25.0, 1.25), PlateLogic.decodePerSide(stored.platePerSideText))
        assertEquals(
            75.0,
            PlateLogic.totalKg(
                PlateBar.kgOf(PlateBar.CUSTOM, stored.plateBarCustomKg!!),
                PlateLogic.decodePerSide(stored.platePerSideText),
            ),
            0.0,
        )

        val reloaded = repository.loadSession(result.getOrThrow())!!.exercises.single().sets.single()
        assertEquals("75", WeightLogic.formatKg(reloaded.weightKg!!))
        assertEquals(10, reloaded.reps)
        assertEquals(750.0, WeightLogic.setVolume(reloaded.weightKg, reloaded.reps), 0.0)
    }

    @Test
    fun nonPlateSetNeverStoresPlateColumns() = runTest {
        val curl = exercise("curl")
        db.exerciseDao().insertIgnore(listOf(curl))

        // 就算调用方误传了配重片字段，非 PLATE 组也必须存 null
        repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = listOf(
                SessionExerciseDraft(
                    exercise = curl,
                    sets = listOf(
                        SessionSetDraft(
                            id = "set-weighted",
                            mode = WeightMode.WEIGHTED,
                            normalKgText = "60",
                            extraKgText = "",
                            repsText = "8",
                            plateBarId = PlateBar.W.name,
                            plateBarCustomKg = 10.0,
                            platePerSideKg = listOf(25.0),
                        ),
                    ),
                ),
            ),
        ).getOrThrow()

        val stored = db.backupDao().allSets().single()
        assertEquals(60.0, stored.weightKg!!, 0.0)
        assertNull(stored.plateBarId)
        assertNull(stored.plateBarCustomKg)
        assertNull(stored.platePerSideText)
    }

    @Test
    fun plateSetWithoutPlatesStoresBarOnly() = runTest {
        val curl = exercise("curl")
        db.exerciseDao().insertIgnore(listOf(curl))

        repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = listOf(
                SessionExerciseDraft(
                    exercise = curl,
                    sets = listOf(
                        SessionSetDraft(
                            id = "set-empty-plates",
                            mode = WeightMode.PLATE,
                            normalKgText = "20",
                            extraKgText = "",
                            repsText = "5",
                            plateBarId = PlateBar.OLYMPIC.name,
                            plateBarCustomKg = 0.0,
                            platePerSideKg = emptyList(),
                        ),
                    ),
                ),
            ),
        ).getOrThrow()

        val stored = db.backupDao().allSets().single()
        assertEquals(20.0, stored.weightKg!!, 0.0)
        assertEquals(PlateBar.OLYMPIC.name, stored.plateBarId)
        // 没插片就不写空串，保持「没有明细」与「明细为空」是同一种状态
        assertNull(stored.platePerSideText)
        assertEquals(emptyList<Double>(), PlateLogic.decodePerSide(stored.platePerSideText))
    }

    private fun exercise(id: String): ExerciseEntity {
        return ExerciseEntity(
            id = id,
            name = "弯举",
            bodyPart = BodyPart.ARMS.name,
            equipmentType = EquipmentType.FREE_WEIGHT.name,
            weightMode = WeightMode.WEIGHTED.name,
            isCustom = true,
            aliases = null,
            createdAt = 1L,
            originalName = "弯举",
        )
    }
}
