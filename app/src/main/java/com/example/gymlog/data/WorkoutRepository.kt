package com.example.gymlog.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import java.time.LocalDate
import java.util.UUID

data class SessionExercise(
    val exercise: ExerciseEntity,
    val sets: List<WorkoutSetEntity>,
    val durationMillis: Long? = null,
    /** 动作实例 UUID；旧记录没有（null），不猜测。 */
    val exerciseDraftId: String? = null,
    /** 与有氧共用的显示顺序。纯力量会话仍按部位分组显示。 */
    val sortOrder: Int = 0,
    /** 记录当时的肌群分类快照；旧记录为 null。 */
    val bodyCategoryIdSnapshot: String? = null,
)

data class SessionDetail(
    val session: WorkoutSessionEntity,
    /**
     * 力量实例。有氧会话的这里为空；混合会话请与 [cardioRecords] 一起按
     * [SessionExercise.sortOrder] / [CardioRecordEntity.sortOrder] 归并显示。
     */
    val exercises: List<SessionExercise>,
    val cardioRecords: List<CardioRecordEntity> = emptyList(),
)

data class SessionSetDraft(
    val id: String,
    val mode: WeightMode,
    val normalKgText: String,
    val extraKgText: String,
    val repsText: String,
    /** 只有配重片模式会用到；其它模式忽略（写库时也一律存 null）。 */
    val plateBarId: String? = null,
    val plateBarCustomKg: Double? = null,
    val platePerSideKg: List<Double> = emptyList(),
)

/**
 * 一个力量动作实例的待保存数据。
 *
 * [exerciseDraftId] 是实例身份：同一个动作加两次必须传两个不同的值。默认给随机 UUID 只是为了
 * 让调用方不必手写；真实草稿用的是 `DraftExerciseUi.id`，由编辑页在添加动作时生成并持久化。
 */
data class SessionExerciseDraft(
    val exercise: ExerciseEntity,
    val sets: List<SessionSetDraft>,
    val durationMillis: Long? = null,
    val exerciseDraftId: String = UUID.randomUUID().toString(),
    /** 在整次训练里的显示顺序（力量与有氧共用一套序号）。 */
    val sortOrder: Int = 0,
    /** 添加/上次保存时的肌群分类快照；null 表示旧数据，继续保持 null。 */
    val bodyCategoryIdSnapshot: String? = null,
)

/**
 * 一个有氧动作实例的待保存数据。
 *
 * 有氧不产生 `workout_sets` 行，也不写动作耗时表：自己的 [durationMillis] 就是统计口径。
 * [trackingType] 用添加动作时冻结的类型，而不是动作库当前类型。
 */
data class SessionCardioDraft(
    val exercise: ExerciseEntity,
    val trackingType: TrackingType,
    val durationMillis: Long,
    val distanceMeters: Long? = null,
    val rounds: Int? = null,
    val repsPerRound: Int? = null,
    val note: String? = null,
    val exerciseDraftId: String = UUID.randomUUID().toString(),
    val sortOrder: Int = 0,
)

class WorkoutRepository(
    private val sessionDao: WorkoutSessionDao,
    private val exerciseDao: ExerciseDao,
    private val bodyRecordDao: BodyRecordDao,
    private val exerciseDurationDao: ExerciseDurationDao? = null,
    private val cardioRecordDao: CardioRecordDao? = null,
    /**
     * 做组 PR 的最低次数，默认取 [PersonalRecordLogic.DEFAULT_MIN_WORKING_REPS]。
     *
     * 传的是取值函数而不是 Int：保存 PR 时（训练保存、删除、全量重建）都要读**当下**的设置，
     * 用户改完门槛马上点「刷新成绩」也能立刻生效，不会用到构造时的旧值。
     */
    private val workingPrMinRepsProvider: () -> Int = {
        PersonalRecordLogic.DEFAULT_MIN_WORKING_REPS
    },
    /** 仅用于把一次保存（Session + 组 + 有氧 + 时长）放进一个事务；单测里可以传 null。 */
    private val database: GymLogDatabase? = null,
) {
    fun observeHistory(): Flow<List<SessionDetail>> {
        val durations = exerciseDurationDao?.observeAll() ?: flowOf(emptyList())
        val cardio = cardioRecordDao?.observeAll() ?: flowOf(emptyList())
        return combine(
            sessionDao.observeAllWithSets(),
            durations,
            cardio,
        ) { rows, durationRows, cardioRows ->
            rows.toDetails(
                durationRows.groupBy { it.sessionId },
                cardioRows.groupBy { it.sessionId },
            )
        }.flowOn(Dispatchers.IO)
    }

    fun observeAllSetsForPr(): Flow<List<SetForPrRow>> {
        return sessionDao.observeAllSetsForPr().flowOn(Dispatchers.IO)
    }

    /** 某个动作的有氧历史，日期倒序；没有注入有氧 DAO 时为空流（单测/旧构造兼容）。 */
    fun observeCardioForExercise(exerciseId: String): Flow<List<CardioRecordEntity>> {
        val dao = cardioRecordDao ?: return flowOf(emptyList())
        return dao.observeForExercise(exerciseId).flowOn(Dispatchers.IO)
    }

    fun observeTrainedPartsByDate(
        startDate: LocalDate,
        endDate: LocalDate,
    ): Flow<Map<LocalDate, List<String>>> {
        return combine(
            sessionDao.observeSetsInRange(
                startEpochDay = startDate.toEpochDay(),
                endEpochDay = endDate.toEpochDay(),
            ),
            bodyRecordDao.observeMeasurements(),
        ) { sets, measurements ->
            val rows = sets.groupBy { it.dateEpochDay to it.part }.map { (key, daySets) ->
                DatePartRow(
                    dateEpochDay = key.first,
                    part = key.second,
                    volume = daySets.sumOf { set ->
                        val bodyWeight = WeightLogic.bodyWeightKg(measurements, set.dateEpochDay)
                        val load = WeightLogic.effectiveKg(
                            WeightMode.fromStorage(set.weightMode),
                            set.weightKg,
                            bodyWeight,
                        )
                        WeightLogic.setVolume(load, set.reps)
                    },
                )
            }
            groupDateParts(rows)
        }.flowOn(Dispatchers.IO)
    }

    suspend fun latestSetForExercise(exerciseId: String): WorkoutSetEntity? {
        return sessionDao.latestSetForExercise(exerciseId)
    }

    suspend fun findExercise(id: String): ExerciseEntity? = exerciseDao.getById(id)

    suspend fun loadSession(id: String): SessionDetail? {
        val row = sessionDao.getWithSets(id) ?: return null
        val durations = exerciseDurationDao?.forSession(id).orEmpty()
        val cardio = cardioRecordDao?.forSession(id).orEmpty()
        return listOf(row)
            .toDetails(mapOf(id to durations), mapOf(id to cardio))
            .firstOrNull()
    }

    /**
     * 保存一次训练（新建或覆盖编辑）。
     *
     * 数据链路：Session → `workout_sets`（力量） → `cardio_records`（有氧） → `exercise_durations`
     * （力量动作耗时）。四者在同一个事务里写入或替换，避免出现「有 Session 没有组」或
     * 「组还在、耗时已经没了」的半截状态。
     *
     * 有氧与力量可以同时存在，也可以只有其中一种；两边都为空才算失败。
     * 没有有效组的力量实例直接丢弃（不报错、不产生孤立耗时）；没有时长的有氧实例同样不落库。
     *
     * 编辑已有 Session 时，旧库里「本来就没有对应力量组」的耗时行（旧版两次事务之间被中断留下的）
     * 会原样保留，见 [orphanDurationRows]；用户主动删掉的动作仍按本次替换删除。
     */
    suspend fun saveSession(
        sessionId: String?,
        dateEpochDay: Long,
        note: String,
        exercises: List<SessionExerciseDraft>,
        cardioRecords: List<SessionCardioDraft> = emptyList(),
        durationMillis: Long = 0L,
    ): Result<String> {
        val validated = ArrayList<WorkoutSetEntity>()
        val savedInstances = ArrayList<SessionExerciseDraft>()
        exercises.forEach { draft ->
            // 空力量实例不保存：没有勾选任何一组就等于没做，连耗时行也不该留下。
            if (draft.sets.isEmpty()) return@forEach
            draft.sets.forEachIndexed { index, set ->
                val weight = WeightLogic.storedWeightKg(
                    set.mode,
                    set.normalKgText,
                    set.extraKgText,
                )
                if (weight.isFailure) {
                    return Result.failure(weight.exceptionOrNull()!!)
                }
                val storedKg = weight.getOrNull()
                if (set.mode == WeightMode.BODYWEIGHT && storedKg != null) {
                    return Result.failure(IllegalArgumentException("BODYWEIGHT_HAS_KG"))
                }
                val reps = set.repsText.trim().toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("REPS_REQUIRED"))
                if (reps < 0) {
                    return Result.failure(IllegalArgumentException("REPS_REQUIRED"))
                }
                val isPlate = set.mode == WeightMode.PLATE
                validated += WorkoutSetEntity(
                    id = set.id,
                    sessionId = "",
                    exerciseId = draft.exercise.id,
                    exerciseOrder = draft.sortOrder,
                    setIndex = index + 1,
                    weightMode = set.mode.name,
                    weightKg = storedKg,
                    reps = reps,
                    note = null,
                    // 配重片明细只对 PLATE 组有意义；重量本身仍是 storedKg（杆 + 每侧片 × 2）
                    plateBarId = if (isPlate) set.plateBarId else null,
                    plateBarCustomKg = if (isPlate) set.plateBarCustomKg else null,
                    platePerSideText = if (isPlate) {
                        PlateLogic.encodePerSide(set.platePerSideKg).ifEmpty { null }
                    } else {
                        null
                    },
                    exerciseDraftId = draft.exerciseDraftId,
                    sortOrder = draft.sortOrder,
                )
            }
            savedInstances += draft
        }

        val validatedCardio = ArrayList<CardioRecordEntity>()
        cardioRecords.forEach { draft ->
            if (draft.exerciseDraftId.isBlank()) {
                return Result.failure(IllegalArgumentException("EXERCISE_DRAFT_ID_REQUIRED"))
            }
            // 没有时长的有氧还没形成记录（例如只添加了动作），不落库。
            if (draft.durationMillis <= 0L) return@forEach
            val distance = draft.distanceMeters
            // 0 与负数都是「填了个空值」：没记录请传 null，不把 0 当没填
            if (distance != null && distance <= 0L) {
                return Result.failure(IllegalArgumentException("BAD_CARDIO_DISTANCE"))
            }
            draft.rounds?.let { rounds ->
                if (rounds <= 0) return Result.failure(IllegalArgumentException("BAD_CARDIO_ROUNDS"))
            }
            draft.repsPerRound?.let { reps ->
                if (reps <= 0) return Result.failure(IllegalArgumentException("BAD_CARDIO_REPS"))
            }
            validatedCardio += CardioRecordEntity(
                id = "cardio-${draft.exerciseDraftId}",
                sessionId = "",
                exerciseId = draft.exercise.id,
                exerciseNameSnapshot = draft.exercise.originalOrName(),
                trackingTypeSnapshot = draft.trackingType.storage,
                exerciseDraftId = draft.exerciseDraftId,
                dateEpochDay = dateEpochDay,
                durationMillis = draft.durationMillis,
                distanceMeters = distance,
                rounds = draft.rounds,
                repsPerRound = draft.repsPerRound,
                note = draft.note?.trim()?.ifEmpty { null },
                sortOrder = draft.sortOrder,
            )
        }

        if (validated.isEmpty() && validatedCardio.isEmpty()) {
            // 既没有有效力量组、也没有有氧记录：保持原来的提示语义。
            return Result.failure(
                IllegalArgumentException(if (exercises.isEmpty()) "NO_EXERCISES" else "NO_SETS"),
            )
        }

        val previousExerciseIds = sessionId?.let { loadSession(it) }
            ?.let { detail ->
                detail.exercises.map { it.exercise.id } + detail.cardioRecords.map { it.exerciseId }
            }
            .orEmpty()
        val id = sessionId ?: UUID.randomUUID().toString()
        val createdAt = sessionId?.let { sessionDao.getCreatedAt(it) } ?: System.currentTimeMillis()
        val now = System.currentTimeMillis()
        val session = WorkoutSessionEntity(
            id = id,
            dateEpochDay = dateEpochDay,
            note = note.trim().ifEmpty { null },
            createdAt = createdAt,
            durationMillis = durationMillis.coerceAtLeast(0L),
        )
        // 有氧行的日期跟随 Session：改期时同事务一起改，统计不会落到旧日期。
        val cardioRows = validatedCardio.map {
            it.copy(sessionId = id, dateEpochDay = dateEpochDay, createdAt = now, updatedAt = now)
        }
        // 只为真正保存下来的力量实例写耗时，空实例不会留下孤儿行。
        val durationRows = savedInstances.mapNotNull { draft ->
            val duration = draft.durationMillis?.takeIf { it > 0L } ?: return@mapNotNull null
            ExerciseDurationEntity(
                id = "$id-${draft.exerciseDraftId}",
                sessionId = id,
                exerciseId = draft.exercise.id,
                exerciseOrder = draft.sortOrder,
                durationMillis = duration,
                createdAt = now,
                exerciseDraftId = draft.exerciseDraftId,
                bodyCategoryIdSnapshot = draft.bodyCategoryIdSnapshot,
                sortOrder = draft.sortOrder,
            )
        }
        val write: suspend () -> Unit = {
            // 必须在替换之前读旧数据（同一事务内，读到的就是本次即将被覆盖的那一份）：
            // 旧库里「本来就没有对应力量组」的耗时行原样带回，编辑保存不会把它删掉。
            val preserved = if (sessionId == null) {
                emptyList()
            } else {
                orphanDurationRows(sessionId, durationRows)
            }
            sessionDao.replaceSession(session, validated.map { it.copy(sessionId = id) })
            cardioRecordDao?.replaceForSession(id, cardioRows)
            exerciseDurationDao?.replaceForSession(id, durationRows + preserved)
        }
        val db = database
        if (db != null) db.withTransaction { write() } else write()
        refreshPersonalRecords(
            (previousExerciseIds + exercises.map { it.exercise.id }).distinct(),
        )
        return Result.success(id)
    }

    /**
     * 找出旧数据里「没有任何对应力量组」的耗时行，供保存时原样写回。
     *
     * 匹配规则与 [toDetail] 的实例组装完全一致：有 `exerciseDraftId` 时按它匹配，
     * 旧行（UUID 为 null）退回 `exerciseId + exerciseOrder`；不猜测、不生成 UUID。
     *
     * 只挑保存**之前**就已经没有组的行 —— 用户主动删掉的动作在保存前是有组的，
     * 因此仍会随本次替换一起删除。返回的行不做任何改写（id / 时长 / 分类快照 / 动作都保留）。
     */
    private suspend fun orphanDurationRows(
        sessionId: String,
        newRows: List<ExerciseDurationEntity>,
    ): List<ExerciseDurationEntity> {
        val dao = exerciseDurationDao ?: return emptyList()
        val oldSets = sessionDao.getWithSets(sessionId)?.sets.orEmpty()
        val newIds = newRows.mapTo(HashSet()) { it.id }
        return dao.forSession(sessionId).filter { row ->
            if (row.id in newIds) return@filter false
            val hasInstance = oldSets.any { set ->
                if (row.exerciseDraftId != null) {
                    set.exerciseDraftId == row.exerciseDraftId
                } else {
                    set.exerciseDraftId == null &&
                        set.exerciseId == row.exerciseId &&
                        set.exerciseOrder == row.exerciseOrder
                }
            }
            !hasInstance
        }
    }

    suspend fun deleteSession(session: WorkoutSessionEntity) {
        val detail = loadSession(session.id)
        val exerciseIds = detail
            ?.let { it.exercises.map { item -> item.exercise.id } + it.cardioRecords.map { row -> row.exerciseId } }
            .orEmpty()
        // cardio_records / workout_sets / exercise_durations 都是 sessionId 上的 CASCADE，
        // 删除 Session 行时由外键一并清掉。
        sessionDao.deleteSession(session)
        refreshPersonalRecords(exerciseIds)
    }

    /**
     * 按当前规则重算**所有**动作的 PR —— 「刷新成绩」按钮和升级后的自愈都走这里。
     *
     * 分两步：先只读地把结果全算出来，再统一写回。
     * - 计算阶段抛异常 ⇒ 一条都不写，旧 PR 原样保留；
     * - 写入阶段有 [database] 时包在一个事务里 ⇒ 不会出现「一半动作是新规则、一半是旧规则」。
     *
     * 只写真正发生变化的动作，重复点击不会产生多余写入。
     *
     * @return 实际发生变化的动作数量（用于「刷新成绩」的结果提示）。
     */
    suspend fun rebuildAllPersonalRecords(): Int {
        val byExercise = sessionDao.getAllSetsForPr().groupBy { it.exerciseId }
        val measurements = bodyRecordDao.listMeasurements()
        val threshold = workingPrMinRepsProvider()
        val pending = exerciseDao.allExercises().mapNotNull { exercise ->
            val computed = computeRecords(byExercise[exercise.id].orEmpty(), measurements, threshold)
            if (computed.matches(exercise)) null else PrWrite(exercise.id, computed)
        }
        if (pending.isEmpty()) return 0
        val write: suspend () -> Unit = {
            pending.forEach { item -> item.writeTo(exerciseDao) }
        }
        val db = database
        if (db != null) db.withTransaction { write() } else write()
        return pending.size
    }

    private suspend fun refreshPersonalRecords(exerciseIds: List<String>) {
        val ids = exerciseIds.distinct()
        if (ids.isEmpty()) return
        val byExercise = sessionDao.getSetsForPr(ids).groupBy { it.exerciseId }
        val measurements = bodyRecordDao.listMeasurements()
        val threshold = workingPrMinRepsProvider()
        ids.forEach { exerciseId ->
            PrWrite(
                exerciseId,
                computeRecords(byExercise[exerciseId].orEmpty(), measurements, threshold),
            ).writeTo(exerciseDao)
        }
    }

    private fun computeRecords(
        rows: List<SetForPrRow>,
        measurements: List<BodyMeasurementEntity>,
        minWorkingReps: Int,
    ): ExercisePersonalRecords {
        return PersonalRecordLogic.fromSessions(
            sets = rows.mapNotNull { row ->
                val reps = row.reps ?: return@mapNotNull null
                val bodyWeight = WeightLogic.bodyWeightKg(measurements, row.dateEpochDay)
                PerformedSet(
                    sessionId = row.sessionId,
                    dateEpochDay = row.dateEpochDay,
                    weightKg = WeightLogic.effectiveKg(
                        WeightMode.fromStorage(row.weightMode),
                        row.weightKg,
                        bodyWeight,
                    ),
                    reps = reps,
                    weightMode = row.weightMode,
                )
            },
            minWorkingReps = minWorkingReps,
        )
    }

    /** 一次 PR 写入的最小单元，避免把参数顺序写错。 */
    private data class PrWrite(
        val exerciseId: String,
        val records: ExercisePersonalRecords,
    ) {
        suspend fun writeTo(dao: ExerciseDao) {
            dao.updatePersonalRecords(
                id = exerciseId,
                workingPrWeightKg = records.working?.weightKg,
                workingPrReps = records.working?.reps,
                workingPrWeightMode = records.working?.weightMode,
                workingPrDateEpochDay = records.working?.dateEpochDay,
                maxPrWeightKg = records.max?.weightKg,
                maxPrReps = records.max?.reps,
                maxPrWeightMode = records.max?.weightMode,
                maxPrDateEpochDay = records.max?.dateEpochDay,
            )
        }
    }

    private fun ExercisePersonalRecords.matches(exercise: ExerciseEntity): Boolean {
        return working.sameAs(
            exercise.workingPrWeightKg,
            exercise.workingPrReps,
            exercise.workingPrWeightMode,
            exercise.workingPrDateEpochDay,
        ) && max.sameAs(
            exercise.maxPrWeightKg,
            exercise.maxPrReps,
            exercise.maxPrWeightMode,
            exercise.maxPrDateEpochDay,
        )
    }

    private fun PersonalRecord?.sameAs(
        weightKg: Double?,
        reps: Int?,
        weightMode: String?,
        dateEpochDay: Long?,
    ): Boolean {
        if (this == null) return weightKg == null && reps == null && dateEpochDay == null
        return this.weightKg == weightKg &&
            this.reps == reps &&
            this.weightMode == weightMode &&
            this.dateEpochDay == dateEpochDay
    }

    private suspend fun List<SessionWithSets>.toDetails(
        durationsBySession: Map<String, List<ExerciseDurationEntity>> = emptyMap(),
        cardioBySession: Map<String, List<CardioRecordEntity>> = emptyMap(),
    ): List<SessionDetail> {
        val ids = flatMap { row -> row.sets.map { it.exerciseId } }.distinct()
        val exercises = if (ids.isEmpty()) {
            emptyMap()
        } else {
            sessionDao.getExercisesByIds(ids).associateBy { it.id }
        }
        return map { row ->
            row.toDetail(
                exercises = exercises,
                durations = durationsBySession[row.session.id].orEmpty(),
                cardio = cardioBySession[row.session.id].orEmpty(),
            )
        }
    }

    /**
     * 组装一次训练的详情。
     *
     * 力量实例按 `exerciseDraftId` 分组（旧行没有 UUID 时退回 `exerciseId + exerciseOrder`），
     * 不再用 `exerciseId` 去重——同一个动作重复添加会得到两个独立实例。
     *
     * 顺序规则：纯力量会话沿用部位分组；有有氧的会话按统一的 `sortOrder` 排序，两个列表的
     * `sortOrder` 都取自同一次训练里的位置，调用方可以按它归并显示。
     */
    private fun SessionWithSets.toDetail(
        exercises: Map<String, ExerciseEntity>,
        durations: List<ExerciseDurationEntity>,
        cardio: List<CardioRecordEntity>,
    ): SessionDetail {
        val strength = strengthInstances(exercises, durations)
        val ordered = if (cardio.isEmpty()) {
            strength.sortedGroupingBodyPart {
                ExerciseClassification.exerciseGroupingKey(it.exercise)
            }
        } else {
            strength.sortedWith(
                compareBy<SessionExercise> { it.sortOrder }
                    .thenBy { it.exercise.name },
            )
        }
        return SessionDetail(
            session = session,
            exercises = ordered,
            cardioRecords = cardio.sortedWith(
                compareBy<CardioRecordEntity> { it.sortOrder }
                    .thenBy { it.createdAt },
            ),
        )
    }

    private fun SessionWithSets.strengthInstances(
        exercises: Map<String, ExerciseEntity>,
        durations: List<ExerciseDurationEntity>,
    ): List<SessionExercise> {
        // 旧数据没有实例 UUID：用 (exerciseId, exerciseOrder) 作为退化的分组键，不生成 UUID。
        data class InstanceKey(val draftId: String?, val exerciseId: String, val exerciseOrder: Int)

        val grouped = sets.groupBy {
            InstanceKey(it.exerciseDraftId, it.exerciseId, it.exerciseOrder)
        }
        return grouped.map { (key, rows) ->
            val entity = exercises[key.exerciseId] ?: ExerciseEntity(
                id = key.exerciseId,
                name = "未知动作",
                originalName = "未知动作",
                bodyPart = BodyPart.OTHER.name,
                equipmentType = EquipmentType.OTHER.name,
                weightMode = WeightMode.WEIGHTED.name,
                isCustom = true,
                aliases = null,
                createdAt = 0L,
            )
            val durationRow = if (key.draftId != null) {
                durations.firstOrNull { it.exerciseDraftId == key.draftId }
            } else {
                durations.firstOrNull {
                    it.exerciseDraftId == null &&
                        it.exerciseOrder == key.exerciseOrder &&
                        it.exerciseId == key.exerciseId
                }
            }
            SessionExercise(
                exercise = entity,
                sets = rows.sortedBy { it.setIndex },
                durationMillis = durationRow?.durationMillis,
                exerciseDraftId = key.draftId,
                sortOrder = rows.minOf { it.sortOrder },
                bodyCategoryIdSnapshot = durationRow?.bodyCategoryIdSnapshot,
            )
        }
    }

    companion object {
        internal fun groupDateParts(rows: List<DatePartRow>): Map<LocalDate, List<String>> {
            return rows
                .groupBy { LocalDate.ofEpochDay(it.dateEpochDay) }
                .toSortedMap()
                .mapValues { (_, dayRows) ->
                    dayRows
                        .sortedWith(
                            compareByDescending<DatePartRow> { it.volume }
                                .thenBy { BodyPart.rank(it.part) },
                        )
                        .map { it.part }
                        .distinct()
                }
        }
    }
}
