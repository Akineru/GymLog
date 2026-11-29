package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.AvatarImageBackup
import com.example.gymlog.data.BackupCodec
import com.example.gymlog.data.BackupRepository
import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.CardioRecordEntity
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseDurationEntity
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.ExerciseMuscleEntity
import com.example.gymlog.data.ExerciseRepository
import com.example.gymlog.data.GymLogDatabase
import com.example.gymlog.data.GymLogSnapshot
import com.example.gymlog.data.ProfileAvatarStore
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import com.example.gymlog.data.WorkoutRepository
import com.example.gymlog.data.WorkoutSessionEntity
import com.example.gymlog.data.WorkoutSetEntity
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 备份 v4：有氧记录与实例身份进备份，v1–v3 老文件仍可导入。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupV4Test {
    private lateinit var db: GymLogDatabase
    private lateinit var repository: BackupRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, GymLogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = BackupRepository(
            database = db,
            backupDao = db.backupDao(),
            exerciseRepository = ExerciseRepository(db.exerciseDao(), db.exerciseMuscleDao()),
            workoutRepository = WorkoutRepository(
                db.sessionDao(),
                db.exerciseDao(),
                db.bodyRecordDao(),
            ),
            avatarStore = ProfileAvatarStore(context),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roundTripKeepsCardioAndInstanceIdentity() = runTest {
        seedMixedSession()
        val original = repository.exportSnapshot()
        assertEquals(1, original.cardioRecords.size)

        val encoded = BackupCodec.encode(original, exportedAt = 1L)
        val json = JSONObject(encoded)
        assertEquals(4, json.getInt("version"))
        assertEquals(1, json.getJSONArray("cardioRecords").length())

        val decoded = BackupCodec.decode(encoded)
        assertEquals(original, decoded)

        // 真正写回库：有氧与实例字段都要原样还原
        repository.importSnapshot(decoded)
        val cardio = db.backupDao().allCardioRecords().single()
        assertEquals("cardio-1", cardio.id)
        assertEquals("s1", cardio.sessionId)
        assertEquals("ex-run", cardio.exerciseId)
        assertEquals("跑步", cardio.exerciseNameSnapshot)
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, cardio.trackingTypeSnapshot)
        assertEquals("draft-run", cardio.exerciseDraftId)
        assertEquals(20_000L, cardio.dateEpochDay)
        assertEquals(1_200_000L, cardio.durationMillis)
        assertEquals(3_521L, cardio.distanceMeters)
        assertEquals(4, cardio.rounds)
        assertEquals(30, cardio.repsPerRound)
        assertEquals("跑完拉伸", cardio.note)
        assertEquals(1, cardio.sortOrder)

        val set = db.backupDao().allSets().single()
        assertEquals("draft-squat", set.exerciseDraftId)
        assertEquals(0, set.sortOrder)
        val duration = db.backupDao().allExerciseDurations().single()
        assertEquals("draft-squat", duration.exerciseDraftId)
        assertEquals("body_legs", duration.bodyCategoryIdSnapshot)
        assertEquals(0, duration.sortOrder)
        val squat = db.backupDao().allExercises().first { it.id == "ex-squat" }
        assertEquals(TrackingType.STRENGTH.storage, squat.trackingType)
        val run = db.backupDao().allExercises().first { it.id == "ex-run" }
        assertEquals(TrackingType.CARDIO_CONTINUOUS.storage, run.trackingType)
    }

    @Test
    fun v3FileImportsWithEmptyCardioAndLegacyDefaults() = runTest {
        seedMixedSession()
        val encoded = BackupCodec.encode(repository.exportSnapshot(), exportedAt = 1L)
        val asV3 = JSONObject(encoded).put("version", 3).apply {
            remove("cardioRecords")
            val exercises = getJSONArray("exercises")
            for (i in 0 until exercises.length()) exercises.getJSONObject(i).remove("trackingType")
            val sets = getJSONArray("sets")
            for (i in 0 until sets.length()) {
                sets.getJSONObject(i).remove("exerciseDraftId")
                sets.getJSONObject(i).remove("sortOrder")
            }
            val durations = getJSONArray("exerciseDurations")
            for (i in 0 until durations.length()) {
                durations.getJSONObject(i).remove("exerciseDraftId")
                durations.getJSONObject(i).remove("bodyCategoryIdSnapshot")
                durations.getJSONObject(i).remove("sortOrder")
            }
        }

        val decoded = BackupCodec.decode(asV3.toString())
        assertTrue(decoded.cardioRecords.isEmpty())
        assertTrue(decoded.exercises.all { it.trackingType == TrackingType.STRENGTH.storage })
        assertNull(decoded.sets.single().exerciseDraftId)
        assertEquals(decoded.sets.single().exerciseOrder, decoded.sets.single().sortOrder)
        assertNull(decoded.exerciseDurations.single().exerciseDraftId)
        assertNull(decoded.exerciseDurations.single().bodyCategoryIdSnapshot)

        // 导入老备份：库里原有的有氧行被清掉，不留下挂在不存在的旧 Session 上的数据
        repository.importSnapshot(decoded)
        assertTrue(db.backupDao().allCardioRecords().isEmpty())
        assertEquals(1, db.backupDao().allSets().size)
        assertNull(db.backupDao().allSets().single().exerciseDraftId)
    }

    @Test
    fun exportedPresetMuscleLinksAreNotDuplicated() = runTest {
        // 预设动作同时在库里存了映射、又由代码补全预设映射；导出不能写出重复 (动作, 肌群)。
        seedMixedSession()
        val presetId = "preset_barbell_bench_press"
        db.exerciseDao().insertIgnore(listOf(exercise(presetId, TrackingType.STRENGTH)))
        db.backupDao().insertExerciseMuscles(
            listOf(
                ExerciseMuscleEntity(
                    exerciseId = presetId,
                    muscleId = "pectoralis_major",
                    role = "PRIMARY",
                    sortOrder = 0,
                ),
            ),
        )

        val encoded = BackupCodec.encode(repository.exportSnapshot(), exportedAt = 1L)
        val links = JSONObject(encoded).getJSONArray("exerciseMuscles")
        val keys = (0 until links.length()).map { i ->
            val row = links.getJSONObject(i)
            row.getString("exerciseId") to row.getString("muscleId")
        }
        assertEquals(keys.size, keys.toSet().size)

        // 自己导出的文件必须能再导入（回归：DUPLICATE_MUSCLE_LINK）
        val decoded = BackupCodec.decode(encoded)
        repository.importSnapshot(decoded)
        assertEquals(1, db.backupDao().allSessions().size)
    }

    @Test
    fun oldBackupWithDuplicateMuscleLinksCanStillBeImported() = runTest {
        // 旧版 App 导出的文件把预设动作的肌群映射写了两遍，导入端必须容忍重复，
        // 否则用户手上的旧备份一律报「无法读取这份备份」。
        seedMixedSession()
        db.backupDao().insertExerciseMuscles(
            listOf(
                ExerciseMuscleEntity(
                    exerciseId = "ex-squat",
                    muscleId = "quadriceps",
                    role = "PRIMARY",
                    sortOrder = 0,
                ),
            ),
        )
        val encoded = BackupCodec.encode(repository.exportSnapshot(), exportedAt = 1L)
        val json = JSONObject(encoded)
        val links = json.getJSONArray("exerciseMuscles")
        val duplicate = links.getJSONObject(0)
        links.put(duplicate)

        val decoded = BackupCodec.decode(json.toString())
        val keys = decoded.exerciseMuscles.map { it.exerciseId to it.muscleId }
        assertEquals(keys.size, keys.toSet().size)
        repository.importSnapshot(decoded)
        assertEquals(1, db.backupDao().allSessions().size)
    }

    @Test
    fun unknownVersionIsRejected() = runTest {
        seedMixedSession()
        val encoded = BackupCodec.encode(repository.exportSnapshot(), exportedAt = 1L)
        listOf(0, 5).forEach { version ->
            val error = runCatching {
                BackupCodec.decode(JSONObject(encoded).put("version", version).toString())
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals("UNSUPPORTED", error?.message)
        }
    }

    @Test
    fun cardioRecordPointingToMissingSessionIsRejectedWithoutTouchingData() = runTest {
        seedMixedSession()
        val snapshot = repository.exportSnapshot()
        val broken = snapshot.copy(
            cardioRecords = snapshot.cardioRecords.map { it.copy(sessionId = "missing") },
        )
        val error = runCatching { repository.importSnapshot(broken) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        // 校验在事务之前失败：原有数据（含有氧）一条不动
        assertEquals(1, db.backupDao().allCardioRecords().size)
        assertEquals(1, db.backupDao().allSessions().size)
    }

    @Test
    fun importReplacesExistingCardioRows() = runTest {
        seedMixedSession()
        val snapshot = repository.exportSnapshot()
        repository.importSnapshot(
            snapshot.copy(
                cardioRecords = listOf(
                    snapshot.cardioRecords.single().copy(
                        id = "cardio-2",
                        exerciseDraftId = "draft-run-2",
                        durationMillis = 600_000L,
                    ),
                ),
            ),
        )
        val rows = db.backupDao().allCardioRecords()
        assertEquals(1, rows.size)
        assertEquals("cardio-2", rows.single().id)
        assertEquals(600_000L, rows.single().durationMillis)
    }

    // ---- 有氧数值边界：时长必填 > 0；距离 / 组数 / 每组次数允许 null，非 null 必须 > 0 ----

    @Test
    fun cardioDurationZeroOrNegativeIsRejected() = runTest {
        seedMixedSession()
        val before = repository.exportSnapshot()
        listOf(0L, -1L, -1_200_000L).forEach { value ->
            assertCardioRejected(before, "BAD_CARDIO_DURATION") { it.copy(durationMillis = value) }
        }
        assertSnapshotUnchanged(before)
    }

    @Test
    fun cardioWithNullDistanceAndRoundsIsAccepted() = runTest {
        seedMixedSession()
        val snapshot = repository.exportSnapshot()
        repository.importSnapshot(
            snapshot.copy(
                cardioRecords = snapshot.cardioRecords.map {
                    it.copy(distanceMeters = null, rounds = null, repsPerRound = null)
                },
            ),
        )
        val row = db.backupDao().allCardioRecords().single()
        assertNull(row.distanceMeters)
        assertNull(row.rounds)
        assertNull(row.repsPerRound)
        // null 只表示「没记录」，时长本身仍然是必填的
        assertEquals(1_200_000L, row.durationMillis)
    }

    @Test
    fun cardioDistanceZeroOrNegativeIsRejected() = runTest {
        seedMixedSession()
        val before = repository.exportSnapshot()
        listOf(0L, -1L, -3_521L).forEach { value ->
            assertCardioRejected(before, "BAD_CARDIO_DISTANCE") { it.copy(distanceMeters = value) }
        }
        assertSnapshotUnchanged(before)
    }

    @Test
    fun cardioRoundsOrRepsZeroOrNegativeIsRejected() = runTest {
        seedMixedSession()
        val before = repository.exportSnapshot()
        listOf(0, -1, -30).forEach { value ->
            assertCardioRejected(before, "BAD_CARDIO_ROUNDS") { it.copy(rounds = value) }
            assertCardioRejected(before, "BAD_CARDIO_REPS") { it.copy(repsPerRound = value) }
        }
        assertSnapshotUnchanged(before)
    }

    @Test
    fun zeroCardioValuesAreNotTurnedIntoNull() = runTest {
        seedMixedSession()
        val encoded = BackupCodec.encode(repository.exportSnapshot(), exportedAt = 1L)

        // 若解码把 0 当成 null，下面这些文件会「导入成功」；实际必须按原值 0 被拒
        fun decodeWith(field: String, value: Number, extra: Pair<String, Number>? = null): Throwable? {
            val json = JSONObject(encoded)
            json.getJSONArray("cardioRecords").getJSONObject(0).put(field, value)
            extra?.let { (key, other) -> json.getJSONArray("cardioRecords").getJSONObject(0).put(key, other) }
            return runCatching { BackupCodec.decode(json.toString()) }.exceptionOrNull()
        }

        assertEquals("BAD_CARDIO_DURATION", decodeWith("durationMillis", 0L)?.message)
        assertEquals("BAD_CARDIO_DISTANCE", decodeWith("distanceMeters", 0L)?.message)
        assertEquals("BAD_CARDIO_ROUNDS", decodeWith("rounds", 0)?.message)
        assertEquals("BAD_CARDIO_REPS", decodeWith("repsPerRound", 0)?.message)

        // 正常文件（非 0）不会被误伤
        val ok = decodeWith("distanceMeters", 3_521L)
        assertNull(ok)
    }

    /** 用改动过的有氧行导入，断言被拒且错误码匹配。 */
    private suspend fun assertCardioRejected(
        baseline: GymLogSnapshot,
        expectedMessage: String,
        transform: (CardioRecordEntity) -> CardioRecordEntity,
    ) {
        val broken = baseline.copy(cardioRecords = baseline.cardioRecords.map(transform))
        val error = runCatching { repository.importSnapshot(broken) }.exceptionOrNull()
        assertTrue("期望 $expectedMessage，实际 $error", error is IllegalArgumentException)
        assertEquals(expectedMessage, error?.message)
    }

    /** 非法备份在事务之前就被拒：库里的数据必须一条不动。 */
    private suspend fun assertSnapshotUnchanged(baseline: GymLogSnapshot) {
        assertEquals(baseline, repository.exportSnapshot())
        assertEquals(1, db.backupDao().allSessions().size)
        assertEquals(1, db.backupDao().allSets().size)
        assertEquals(1, db.backupDao().allCardioRecords().size)
        assertEquals(1_200_000L, db.backupDao().allCardioRecords().single().durationMillis)
    }

    private suspend fun seedMixedSession() {
        db.exerciseDao().insertIgnore(listOf(exercise("ex-squat", TrackingType.STRENGTH), exercise("ex-run", TrackingType.CARDIO_CONTINUOUS)))
        db.sessionDao().upsertSession(
            WorkoutSessionEntity(id = "s1", dateEpochDay = 20_000L, note = "混合", createdAt = 1L),
        )
        db.sessionDao().upsertSets(
            listOf(
                WorkoutSetEntity(
                    id = "set-1",
                    sessionId = "s1",
                    exerciseId = "ex-squat",
                    exerciseOrder = 0,
                    setIndex = 1,
                    weightMode = WeightMode.WEIGHTED.name,
                    weightKg = 40.0,
                    reps = 10,
                    note = null,
                    exerciseDraftId = "draft-squat",
                    sortOrder = 0,
                ),
            ),
        )
        db.exerciseDurationDao().upsertAll(
            listOf(
                ExerciseDurationEntity(
                    id = "s1-draft-squat",
                    sessionId = "s1",
                    exerciseId = "ex-squat",
                    exerciseOrder = 0,
                    durationMillis = 300_000L,
                    createdAt = 2L,
                    exerciseDraftId = "draft-squat",
                    bodyCategoryIdSnapshot = "body_legs",
                    sortOrder = 0,
                ),
            ),
        )
        db.cardioRecordDao().upsertAll(
            listOf(
                CardioRecordEntity(
                    id = "cardio-1",
                    sessionId = "s1",
                    exerciseId = "ex-run",
                    exerciseNameSnapshot = "跑步",
                    trackingTypeSnapshot = TrackingType.CARDIO_CONTINUOUS.storage,
                    exerciseDraftId = "draft-run",
                    dateEpochDay = 20_000L,
                    durationMillis = 1_200_000L,
                    distanceMeters = 3_521L,
                    rounds = 4,
                    repsPerRound = 30,
                    note = "跑完拉伸",
                    sortOrder = 1,
                    createdAt = 3L,
                    updatedAt = 4L,
                ),
            ),
        )
    }

    private fun exercise(id: String, type: TrackingType): ExerciseEntity = ExerciseEntity(
        id = id,
        name = id,
        originalName = id,
        bodyPart = BodyPart.OTHER.name,
        equipmentType = EquipmentType.OTHER.name,
        weightMode = WeightMode.WEIGHTED.name,
        isCustom = true,
        aliases = null,
        createdAt = 0L,
        bodyCategoryId = "body_legs",
        trackingType = type.storage,
    )
}
