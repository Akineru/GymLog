package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.ExerciseRepository
import com.example.gymlog.data.GymLogDatabase
import com.example.gymlog.data.SessionCardioDraft
import com.example.gymlog.data.SessionExerciseDraft
import com.example.gymlog.data.SessionSetDraft
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import com.example.gymlog.data.WorkoutRepository
import com.example.gymlog.data.WorkoutSessionEntity
import com.example.gymlog.data.WorkoutSetEntity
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

/**
 * 有氧数据链路：实例身份、重复动作、空实例过滤、有氧落库、级联删除与改期同步。
 * 全部用内存 Room，真实走 DAO + Repository + 外键。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardioSessionDataTest {
    private lateinit var db: GymLogDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, GymLogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WorkoutRepository(
            sessionDao = db.sessionDao(),
            exerciseDao = db.exerciseDao(),
            bodyRecordDao = db.bodyRecordDao(),
            exerciseDurationDao = db.exerciseDurationDao(),
            cardioRecordDao = db.cardioRecordDao(),
            database = db,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sameExerciseTwiceStaysIndependent() = runTest {
        val curl = exercise("curl")
        db.exerciseDao().insertIgnore(listOf(curl))

        val firstId = "draft-a"
        val secondId = "draft-b"
        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = listOf(
                draft(curl, firstId, sortOrder = 0, sets = listOf(set("s1", "20", "10"))),
                draft(curl, secondId, sortOrder = 1, sets = listOf(set("s2", "30", "8"))),
            ),
        ).getOrThrow()

        val detail = repository.loadSession(id)!!
        assertEquals(2, detail.exercises.size)
        val byDraft = detail.exercises.associateBy { it.exerciseDraftId }
        assertEquals(setOf(firstId, secondId), byDraft.keys)
        assertEquals(listOf("20", "30"), byDraft.values.map { kgText(it.sets.single()) })
        assertEquals(listOf(0, 1), detail.exercises.map { it.sortOrder })
    }

    @Test
    fun legacyRowsKeepNullUuid() = runTest {
        val curl = exercise("curl")
        db.exerciseDao().insertIgnore(listOf(curl))
        db.sessionDao().upsertSession(
            WorkoutSessionEntity(id = "legacy", dateEpochDay = 19_000L, note = null, createdAt = 1L),
        )
        db.sessionDao().upsertSets(
            listOf(
                WorkoutSetEntity(
                    id = "l1",
                    sessionId = "legacy",
                    exerciseId = "curl",
                    exerciseOrder = 0,
                    setIndex = 1,
                    weightMode = WeightMode.WEIGHTED.name,
                    weightKg = 40.0,
                    reps = 10,
                    note = null,
                ),
                WorkoutSetEntity(
                    id = "l2",
                    sessionId = "legacy",
                    exerciseId = "curl",
                    exerciseOrder = 1,
                    setIndex = 1,
                    weightMode = WeightMode.WEIGHTED.name,
                    weightKg = 45.0,
                    reps = 8,
                    note = null,
                ),
            ),
        )

        val detail = repository.loadSession("legacy")!!
        assertEquals(2, detail.exercises.size)
        assertTrue(detail.exercises.all { it.exerciseDraftId == null })
        assertEquals(listOf(1, 1), detail.exercises.map { it.sets.single().setIndex })
        assertEquals(setOf(40.0, 45.0), detail.exercises.map { it.sets.single().weightKg }.toSet())
    }

    @Test
    fun emptyInstanceLeavesNoOrphanDuration() = runTest {
        val curl = exercise("curl")
        val bench = exercise("bench")
        db.exerciseDao().insertIgnore(listOf(curl, bench))

        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = listOf(
                // 没有有效组：不应落库，也不应留下耗时
                draft(curl, "empty-instance", sortOrder = 0, sets = emptyList(), duration = 90_000L),
                draft(bench, "real-instance", sortOrder = 1, sets = listOf(set("s1", "60", "8")), duration = 120_000L),
            ),
        ).getOrThrow()

        val durations = db.exerciseDurationDao().forSession(id)
        assertEquals(1, durations.size)
        assertEquals("real-instance", durations.single().exerciseDraftId)
        assertEquals("bench", durations.single().exerciseId)
        assertEquals(0, db.sessionDao().getWithSets(id)!!.sets.count { it.exerciseId == "curl" })
    }

    @Test
    fun cardioOnlySessionStoresRecord() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))

        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_100L,
            note = "晚练",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = rope,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 1_800_000L,
                    distanceMeters = null,
                    exerciseDraftId = "cardio-a",
                    sortOrder = 0,
                ),
            ),
        ).getOrThrow()

        val rows = db.cardioRecordDao().forSession(id)
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("跳绳", row.exerciseNameSnapshot)
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, row.trackingTypeSnapshot)
        assertEquals("cardio-a", row.exerciseDraftId)
        assertEquals(1_800_000L, row.durationMillis)
        assertEquals(20_100L, row.dateEpochDay)
        // 有氧不写力量组，也不写动作耗时
        assertEquals(0, db.sessionDao().getWithSets(id)!!.sets.size)
        assertTrue(db.exerciseDurationDao().forSession(id).isEmpty())
        // 详情能读到有氧
        assertEquals(1, repository.loadSession(id)!!.cardioRecords.size)
    }

    @Test
    fun deleteSessionCascadesCardio() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))
        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_100L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = rope,
                    trackingType = TrackingType.CARDIO_UNKNOWN,
                    durationMillis = 600_000L,
                    exerciseDraftId = "cardio-b",
                ),
            ),
        ).getOrThrow()

        repository.deleteSession(
            WorkoutSessionEntity(id = id, dateEpochDay = 20_100L, note = null, createdAt = 0L),
        )

        assertNull(db.sessionDao().getWithSets(id))
        assertTrue(db.cardioRecordDao().forSession(id).isEmpty())
    }

    @Test
    fun dateChangeSyncsCardioDate() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))
        val draft = SessionCardioDraft(
            exercise = rope,
            trackingType = TrackingType.CARDIO_CONTINUOUS,
            durationMillis = 900_000L,
            exerciseDraftId = "cardio-c",
        )
        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_000L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(draft),
        ).getOrThrow()

        repository.saveSession(
            sessionId = id,
            dateEpochDay = 20_005L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(draft),
        ).getOrThrow()

        val rows = db.cardioRecordDao().forSession(id)
        assertEquals(1, rows.size)
        assertEquals(20_005L, rows.single().dateEpochDay)
        assertEquals(20_005L, repository.loadSession(id)!!.session.dateEpochDay)
    }

    @Test
    fun mixedSessionKeepsUnifiedOrderAndSnapshot() = runTest {
        val bench = exercise("bench")
        val run = cardioExercise("ds_1201", "跑步")
        db.exerciseDao().insertIgnore(listOf(bench, run))

        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_200L,
            note = "",
            exercises = listOf(
                draft(
                    bench,
                    "strength-a",
                    sortOrder = 1,
                    sets = listOf(set("s1", "80", "5")),
                    duration = 300_000L,
                    bodyCategoryId = "body_chest",
                ),
            ),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = run,
                    trackingType = TrackingType.CARDIO_INTERVAL,
                    durationMillis = 1_200_000L,
                    rounds = 8,
                    repsPerRound = 20,
                    exerciseDraftId = "cardio-a",
                    sortOrder = 0,
                ),
            ),
        ).getOrThrow()

        val detail = repository.loadSession(id)!!
        assertEquals(1, detail.exercises.size)
        assertEquals(0, detail.cardioRecords.single().sortOrder)
        assertEquals(1, detail.exercises.single().sortOrder)
        assertEquals(8, detail.cardioRecords.single().rounds)
        assertEquals(20, detail.cardioRecords.single().repsPerRound)

        val duration = db.exerciseDurationDao().forSession(id).single()
        assertEquals("strength-a", duration.exerciseDraftId)
        assertEquals("body_chest", duration.bodyCategoryIdSnapshot)
        assertEquals(1, duration.sortOrder)
        assertEquals("body_chest", detail.exercises.single().bodyCategoryIdSnapshot)
    }

    @Test
    fun cardioWithoutDurationIsNotStored() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))
        val result = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_300L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = rope,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 0L,
                    exerciseDraftId = "cardio-empty",
                ),
            ),
        )
        assertTrue(result.isFailure)
        assertEquals(0, db.cardioRecordDao().all().size)
    }

    /**
     * 动作删除入口是「归档」而不是硬删除：`cardio_records.exerciseId` 的 RESTRICT 外键不会触发，
     * 历史有氧记录和训练记录全部保留，也不会因为外键异常崩溃。
     */
    @Test
    fun deletingExerciseWithCardioHistoryArchivesOnly() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))
        val sessionId = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_400L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = rope,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 600_000L,
                    exerciseDraftId = "cardio-del",
                ),
            ),
        ).getOrThrow()

        ExerciseRepository(db.exerciseDao(), db.exerciseMuscleDao()).deleteExercise("ds_2612")

        // 动作行还在，只是归档；有氧历史完好，详情仍能读到动作与快照。
        val stored = db.exerciseDao().getById("ds_2612")
        assertTrue("动作行应保留", stored != null)
        assertTrue("动作应被归档", stored!!.archived)
        assertEquals(1, db.cardioRecordDao().forSession(sessionId).size)
        val detail = repository.loadSession(sessionId)!!
        assertEquals("跳绳", detail.cardioRecords.single().exerciseNameSnapshot)
        assertEquals("ds_2612", detail.cardioRecords.single().exerciseId)
    }

    /** 守护外键：即便有人绕过归档直接删动作，RESTRICT 也会拒绝，不会静默丢掉有氧历史。 */
    @Test
    fun hardDeletingReferencedExerciseIsRejected() = runTest {
        val rope = cardioExercise("ds_2612", "跳绳")
        db.exerciseDao().insertIgnore(listOf(rope))
        val sessionId = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_500L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = rope,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 300_000L,
                    exerciseDraftId = "cardio-keep",
                ),
            ),
        ).getOrThrow()

        var rejected = false
        try {
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM `exercises` WHERE `id` = 'ds_2612'",
            )
        } catch (e: Exception) {
            rejected = true
        }

        assertTrue("存在有氧历史时硬删动作必须被外键拒绝", rejected)
        assertEquals(1, db.cardioRecordDao().forSession(sessionId).size)
        assertTrue(db.exerciseDao().getById("ds_2612") != null)
    }

    @Test
    fun zeroOrNegativeCardioValuesAreRejected() = runTest {
        val run = cardioExercise("ds_0685", "跑步")
        db.exerciseDao().insertIgnore(listOf(run))

        suspend fun attempt(distance: Long? = null, rounds: Int? = null, reps: Int? = null) =
            repository.saveSession(
                sessionId = null,
                dateEpochDay = 20_400L,
                note = "",
                exercises = emptyList(),
                cardioRecords = listOf(
                    SessionCardioDraft(
                        exercise = run,
                        trackingType = TrackingType.CARDIO_CONTINUOUS,
                        durationMillis = 600_000L,
                        distanceMeters = distance,
                        rounds = rounds,
                        repsPerRound = reps,
                        exerciseDraftId = "cardio-bad",
                    ),
                ),
            )

        listOf(0L, -1L).forEach { value ->
            val result = attempt(distance = value)
            assertEquals("BAD_CARDIO_DISTANCE", result.exceptionOrNull()?.message)
        }
        assertEquals("BAD_CARDIO_ROUNDS", attempt(rounds = 0).exceptionOrNull()?.message)
        assertEquals("BAD_CARDIO_ROUNDS", attempt(rounds = -2).exceptionOrNull()?.message)
        assertEquals("BAD_CARDIO_REPS", attempt(reps = 0).exceptionOrNull()?.message)
        assertEquals("BAD_CARDIO_REPS", attempt(reps = -5).exceptionOrNull()?.message)
        assertEquals(0, db.cardioRecordDao().all().size)

        // 留空与正数都正常；0 不是「没填」
        assertTrue(attempt(distance = null).isSuccess)
        assertEquals(1, db.cardioRecordDao().all().size)
        assertNull(db.cardioRecordDao().all().single().distanceMeters)
    }

    @Test
    fun sameCardioExerciseTwiceStaysIndependentAndOrdered() = runTest {
        val run = cardioExercise("ds_0685", "跑步")
        db.exerciseDao().insertIgnore(listOf(run))

        val sessionId = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_500L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = run,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 600_000L,
                    distanceMeters = 2_000L,
                    note = "热身",
                    exerciseDraftId = "cardio-a",
                    sortOrder = 0,
                ),
                SessionCardioDraft(
                    exercise = run,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 1_500_000L,
                    distanceMeters = 5_000L,
                    note = "主练",
                    exerciseDraftId = "cardio-b",
                    sortOrder = 1,
                ),
            ),
        ).getOrThrow()

        val rows = repository.loadSession(sessionId)!!.cardioRecords
        assertEquals(2, rows.size)
        assertEquals(listOf("cardio-cardio-a", "cardio-cardio-b"), rows.map { it.id })
        assertEquals(listOf(0, 1), rows.map { it.sortOrder })
        assertEquals(listOf(600_000L, 1_500_000L), rows.map { it.durationMillis })
        assertEquals(listOf(2_000L, 5_000L), rows.map { it.distanceMeters })
        assertEquals(listOf("热身", "主练"), rows.map { it.note })

        // 只改第一个实例：第二个实例的每个字段都不能动
        repository.saveSession(
            sessionId = sessionId,
            dateEpochDay = 20_500L,
            note = "",
            exercises = emptyList(),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = run,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 700_000L,
                    distanceMeters = 2_500L,
                    note = "热身改",
                    exerciseDraftId = "cardio-a",
                    sortOrder = 0,
                ),
                SessionCardioDraft(
                    exercise = run,
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 1_500_000L,
                    distanceMeters = 5_000L,
                    note = "主练",
                    exerciseDraftId = "cardio-b",
                    sortOrder = 1,
                ),
            ),
        ).getOrThrow()

        val after = repository.loadSession(sessionId)!!.cardioRecords
        assertEquals(2, after.size)
        val first = after.first { it.exerciseDraftId == "cardio-a" }
        val second = after.first { it.exerciseDraftId == "cardio-b" }
        assertEquals(700_000L, first.durationMillis)
        assertEquals(2_500L, first.distanceMeters)
        assertEquals("热身改", first.note)
        assertEquals(1_500_000L, second.durationMillis)
        assertEquals(5_000L, second.distanceMeters)
        assertEquals("主练", second.note)
    }

    private fun draft(
        exercise: ExerciseEntity,
        draftId: String,
        sortOrder: Int,
        sets: List<SessionSetDraft>,
        duration: Long? = null,
        bodyCategoryId: String? = exercise.bodyCategoryId,
    ): SessionExerciseDraft {
        return SessionExerciseDraft(
            exercise = exercise,
            sets = sets,
            durationMillis = duration,
            exerciseDraftId = draftId,
            sortOrder = sortOrder,
            bodyCategoryIdSnapshot = bodyCategoryId,
        )
    }

    private fun set(id: String, kg: String, reps: String): SessionSetDraft {
        return SessionSetDraft(
            id = id,
            mode = WeightMode.WEIGHTED,
            normalKgText = kg,
            extraKgText = "",
            repsText = reps,
        )
    }

    private fun kgText(set: WorkoutSetEntity): String {
        return com.example.gymlog.data.WeightLogic.formatKg(set.weightKg!!)
    }

    private fun exercise(id: String, bodyCategoryId: String = "body_arms"): ExerciseEntity {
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
            bodyCategoryId = bodyCategoryId,
        )
    }

    private fun cardioExercise(id: String, name: String): ExerciseEntity {
        return ExerciseEntity(
            id = id,
            name = name,
            originalName = name,
            bodyPart = BodyPart.OTHER.name,
            equipmentType = EquipmentType.OTHER.name,
            weightMode = WeightMode.BODYWEIGHT.name,
            isCustom = false,
            aliases = null,
            createdAt = 1L,
            trackingType = TrackingType.CARDIO_CONTINUOUS.storage,
        )
    }
}
