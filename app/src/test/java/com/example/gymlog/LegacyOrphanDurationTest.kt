package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseDurationEntity
import com.example.gymlog.data.ExerciseEntity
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
import java.util.UUID

/**
 * 历史耗时兼容：`exercise_durations` 有行、但同 session 没有对应 `workout_sets` 的旧数据。
 *
 * 这种行只可能来自 1.6.5 及以前「组与耗时是两次独立事务」被中断的中间态。编辑并保存这样的
 * Session 时，它必须原样保留；用户主动删掉的动作仍要正常删掉耗时。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyOrphanDurationTest {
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
    fun legacyOrphanDurationIsNotRestoredIntoEditor() = runTest {
        val (orphan, saved) = seedLegacySession()

        val detail = repository.loadSession(SESSION_ID)!!

        // 详情只由 workout_sets 组装：这条耗时不会显示，也不会回到编辑态
        assertEquals(1, detail.exercises.size)
        assertEquals(saved.id, detail.exercises.single().exercise.id)
        assertTrue(detail.exercises.none { it.exercise.id == orphan.id })
    }

    @Test
    fun savingEditedSessionKeepsLegacyOrphanDuration() = runTest {
        val (orphan, saved) = seedLegacySession()
        val before = db.exerciseDurationDao().forSession(SESSION_ID).single()

        saveOnly(saved)

        val after = db.exerciseDurationDao().forSession(SESSION_ID)
        val kept = after.singleOrNull { it.exerciseId == orphan.id }
        assertEquals("孤儿耗时行必须保留", before, kept)
        // 字段逐项核对：不得重算时长、分类或动作身份，也不得补 UUID
        assertEquals("legacy-session-1", kept!!.id)
        assertEquals(SESSION_ID, kept.sessionId)
        assertEquals(orphan.id, kept.exerciseId)
        assertEquals(1, kept.exerciseOrder)
        assertEquals(600_000L, kept.durationMillis)
        assertEquals(1_000L, kept.createdAt)
        assertNull(kept.exerciseDraftId)
        assertNull(kept.bodyCategoryIdSnapshot)
        assertEquals(0, kept.sortOrder)
    }

    @Test
    fun deletingNormalExerciseStillDropsItsDuration() = runTest {
        // 两个正常实例：draft-a 有组也有耗时，draft-b 只有组
        val a = exercise("ex-a")
        val b = exercise("ex-b")
        db.exerciseDao().insertIgnore(listOf(a, b))
        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_200L,
            note = "",
            exercises = listOf(
                strengthDraft(a, "draft-a", sortOrder = 0, duration = 300_000L),
                strengthDraft(b, "draft-b", sortOrder = 1),
            ),
        ).getOrThrow()
        assertEquals(1, db.exerciseDurationDao().forSession(id).size)

        // 用户在编辑器里删掉 draft-a，只保存 draft-b
        repository.saveSession(
            sessionId = id,
            dateEpochDay = 20_200L,
            note = "",
            exercises = listOf(strengthDraft(b, "draft-b", sortOrder = 0)),
        ).getOrThrow()

        assertTrue(db.exerciseDurationDao().forSession(id).isEmpty())
    }

    @Test
    fun newEmptyStrengthInstanceWritesNoDuration() = runTest {
        val a = exercise("ex-a")
        val b = exercise("ex-b")
        db.exerciseDao().insertIgnore(listOf(a, b))

        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_300L,
            note = "",
            exercises = listOf(
                strengthDraft(a, "draft-a", sortOrder = 0, duration = 120_000L),
                // 没有勾选任何一组：整条实例丢弃，也不该留下耗时
                strengthDraft(b, "draft-b", sortOrder = 1, includeSet = false, duration = 90_000L),
            ),
        ).getOrThrow()

        val rows = db.exerciseDurationDao().forSession(id)
        assertEquals(1, rows.size)
        assertEquals(a.id, rows.single().exerciseId)
        assertEquals("draft-a", rows.single().exerciseDraftId)
    }

    @Test
    fun normalStrengthRoundTripStillReplacesDuration() = runTest {
        val a = exercise("ex-a")
        db.exerciseDao().insertIgnore(listOf(a))
        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_400L,
            note = "",
            exercises = listOf(strengthDraft(a, "draft-a", sortOrder = 0, duration = 300_000L)),
        ).getOrThrow()

        // 编辑：改重量与次数、改时长，正常替换
        repository.saveSession(
            sessionId = id,
            dateEpochDay = 20_400L,
            note = "",
            exercises = listOf(
                strengthDraft(
                    a,
                    "draft-a",
                    sortOrder = 0,
                    duration = 420_000L,
                    weight = "45",
                    reps = "8",
                ),
            ),
        ).getOrThrow()

        val rows = db.exerciseDurationDao().forSession(id)
        assertEquals(1, rows.size)
        assertEquals(420_000L, rows.single().durationMillis)
        assertEquals("draft-a", rows.single().exerciseDraftId)
        assertEquals("45.0", db.sessionDao().getWithSets(id)!!.sets.single().weightKg.toString())
    }

    @Test
    fun mixedSessionSaveUnaffected() = runTest {
        val a = exercise("ex-a")
        val run = exercise("ex-run").copy(trackingType = TrackingType.CARDIO_CONTINUOUS.storage)
        db.exerciseDao().insertIgnore(listOf(a, run))

        val id = repository.saveSession(
            sessionId = null,
            dateEpochDay = 20_500L,
            note = "",
            exercises = listOf(strengthDraft(a, "draft-a", sortOrder = 0, duration = 240_000L)),
            cardioRecords = listOf(
                SessionCardioDraft(
                    exercise = run,
                    exerciseDraftId = "draft-run",
                    trackingType = TrackingType.CARDIO_CONTINUOUS,
                    durationMillis = 1_200_000L,
                    distanceMeters = 3_000L,
                    sortOrder = 1,
                ),
            ),
        ).getOrThrow()

        val detail = repository.loadSession(id)!!
        assertEquals(1, detail.exercises.size)
        assertEquals(240_000L, detail.exercises.single().durationMillis)
        assertEquals(1, detail.cardioRecords.size)
        assertEquals(3_000L, detail.cardioRecords.single().distanceMeters)
        // 有氧不进耗时表
        val rows = db.exerciseDurationDao().forSession(id)
        assertEquals(1, rows.size)
        assertEquals(a.id, rows.single().exerciseId)
    }

    @Test
    fun editingLegacySessionWithNewExerciseKeepsOrphanAndNewRow() = runTest {
        val (orphan, saved) = seedLegacySession()
        val before = db.exerciseDurationDao().forSession(SESSION_ID).single()
        val fresh = exercise("ex-fresh")
        db.exerciseDao().insertIgnore(listOf(fresh))

        // 编辑：保留原实例 + 新增一个有效力量动作（实例 UUID 走真实生成规则）
        val savedDraftId = UUID.randomUUID().toString()
        val freshDraftId = UUID.randomUUID().toString()
        repository.saveSession(
            sessionId = SESSION_ID,
            dateEpochDay = 20_100L,
            note = "",
            exercises = listOf(
                strengthDraft(saved, savedDraftId, sortOrder = 0, duration = 300_000L),
                strengthDraft(fresh, freshDraftId, sortOrder = 1, duration = 120_000L),
            ),
        ).getOrThrow()

        val rows = db.exerciseDurationDao().forSession(SESSION_ID)
        assertEquals("两条新耗时 + 一条旧孤儿", 3, rows.size)
        // 孤儿行原样保留，且没有被新行顶掉
        assertEquals(before, rows.single { it.exerciseId == orphan.id })
        // 新行 ID = "<sessionId>-<实例 UUID>"，与旧行的 "<sessionId>-<order>" 不同
        assertEquals("$SESSION_ID-$savedDraftId", rows.single { it.exerciseId == saved.id }.id)
        assertEquals("$SESSION_ID-$freshDraftId", rows.single { it.exerciseId == fresh.id }.id)
        assertTrue(rows.none { it.id == before.id && it.exerciseId != orphan.id })
    }

    @Test
    fun durationRowIdPatternsCannotCollide() = runTest {
        // 旧行 ID：旧版 saveSession 的 "$sessionId-$order"（order 是 Int 序号）
        val legacyOrder = 3
        val legacyId = "$SESSION_ID-$legacyOrder"
        assertEquals("$SESSION_ID-3", legacyId)

        // 新行 ID：现行 saveSession 的 "$sessionId-$exerciseDraftId"，后缀是实例 UUID
        val draftId = UUID.randomUUID().toString()
        val newId = "$SESSION_ID-$draftId"
        assertNull("UUID 后缀不可能是纯整数序号", draftId.toIntOrNull())
        assertTrue(draftId.length == 36 && draftId.count { it == '-' } == 4)
        assertTrue("新旧 ID 后缀不会相等", legacyId != newId)

        // 把两边都真正落库，确认主键并存（不是靠断言「猜」）
        val a = exercise("ex-a")
        val b = exercise("ex-b")
        db.exerciseDao().insertIgnore(listOf(a, b))
        db.sessionDao().upsertSession(
            WorkoutSessionEntity(
                id = SESSION_ID,
                dateEpochDay = 20_600L,
                note = null,
                createdAt = 1_000L,
                durationMillis = 0L,
            ),
        )
        db.exerciseDurationDao().upsertAll(
            listOf(
                ExerciseDurationEntity(legacyId, SESSION_ID, a.id, legacyOrder, 600_000L, 1_000L),
                ExerciseDurationEntity(newId, SESSION_ID, b.id, 0, 300_000L, 2_000L, draftId),
            ),
        )
        assertEquals(2, db.exerciseDurationDao().forSession(SESSION_ID).size)
    }

    /** 造一条旧库状态：`saved` 有组，`orphan` 只有耗时行（无组、无实例 UUID）。 */
    private suspend fun seedLegacySession(): Pair<ExerciseEntity, ExerciseEntity> {
        val orphan = exercise("ex-orphan")
        val saved = exercise("ex-saved")
        db.exerciseDao().insertIgnore(listOf(orphan, saved))

        db.sessionDao().upsertSession(
            WorkoutSessionEntity(
                id = SESSION_ID,
                dateEpochDay = 20_100L,
                note = null,
                createdAt = 1_000L,
                durationMillis = 0L,
            ),
        )
        db.sessionDao().upsertSets(
            listOf(
                WorkoutSetEntity(
                    id = "set-b",
                    sessionId = SESSION_ID,
                    exerciseId = saved.id,
                    exerciseOrder = 0,
                    setIndex = 1,
                    weightMode = WeightMode.WEIGHTED.name,
                    weightKg = 30.0,
                    reps = 10,
                    note = null,
                ),
            ),
        )
        db.exerciseDurationDao().upsertAll(
            listOf(
                ExerciseDurationEntity(
                    id = "$SESSION_ID-1",
                    sessionId = SESSION_ID,
                    exerciseId = orphan.id,
                    exerciseOrder = 1,
                    durationMillis = 600_000L,
                    createdAt = 1_000L,
                ),
            ),
        )
        return orphan to saved
    }

    private suspend fun saveOnly(exercise: ExerciseEntity) {
        repository.saveSession(
            sessionId = SESSION_ID,
            dateEpochDay = 20_100L,
            note = "",
            exercises = listOf(strengthDraft(exercise, "draft-b", sortOrder = 0)),
        ).getOrThrow()
    }

    private fun strengthDraft(
        exercise: ExerciseEntity,
        draftId: String,
        sortOrder: Int,
        duration: Long? = null,
        includeSet: Boolean = true,
        weight: String = "30",
        reps: String = "10",
    ): SessionExerciseDraft {
        return SessionExerciseDraft(
            exercise = exercise,
            sets = if (includeSet) listOf(set("set-$draftId", weight, reps)) else emptyList(),
            durationMillis = duration,
            exerciseDraftId = draftId,
            sortOrder = sortOrder,
        )
    }

    private fun set(id: String, weight: String = "30", reps: String = "10"): SessionSetDraft {
        return SessionSetDraft(
            id = id,
            mode = WeightMode.WEIGHTED,
            normalKgText = weight,
            extraKgText = "",
            repsText = reps,
        )
    }

    private fun exercise(id: String): ExerciseEntity = ExerciseEntity(
        id = id,
        name = id,
        originalName = id,
        bodyPart = BodyPart.CHEST.name,
        equipmentType = EquipmentType.FREE_WEIGHT.name,
        weightMode = WeightMode.WEIGHTED.name,
        isCustom = true,
        aliases = null,
        createdAt = 0L,
        bodyCategoryId = "body_chest",
    )

    private companion object {
        const val SESSION_ID = "legacy-session"
    }
}
