package com.example.gymlog.data

sealed interface AvatarImageBackup {
    data object Unspecified : AvatarImageBackup

    data object None : AvatarImageBackup

    class Jpeg(val bytes: ByteArray) : AvatarImageBackup {
        override fun equals(other: Any?): Boolean {
            return other is Jpeg && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

data class GymLogSnapshot(
    val exercises: List<ExerciseEntity>,
    val sessions: List<WorkoutSessionEntity>,
    val sets: List<WorkoutSetEntity>,
    val profile: BodyProfileEntity?,
    val measurements: List<BodyMeasurementEntity>,
    val legacyRecords: List<WorkoutRecord>,
    val dayNotes: List<DayNoteEntity> = emptyList(),
    val dayKinds: List<DayKindEntity> = emptyList(),
    val exerciseMuscles: List<MuscleLink> = emptyList(),
    val timerRecords: List<TimerRecordEntity>? = null,
    val timerLaps: List<TimerLapEntity>? = null,
    val exerciseDurations: List<ExerciseDurationEntity> = emptyList(),
    /** 有氧记录（v4 起进备份）。v1–v3 的旧文件没有这段，恢复为空列表。 */
    val cardioRecords: List<CardioRecordEntity> = emptyList(),
    val avatarImage: AvatarImageBackup = AvatarImageBackup.Unspecified,
)

fun GymLogSnapshot.validate() {
    val exerciseIds = exercises.map { it.id }
    require(exerciseIds.size == exerciseIds.toSet().size) { "DUPLICATE_EXERCISE" }
    val sessionIds = sessions.map { it.id }
    require(sessionIds.size == sessionIds.toSet().size) { "DUPLICATE_SESSION" }
    val exerciseIdSet = exerciseIds.toSet()
    val sessionIdSet = sessionIds.toSet()
    val setIds = sets.map { it.id }
    require(setIds.size == setIds.toSet().size) { "DUPLICATE_SET" }
    require(sets.all { it.id.isNotBlank() }) { "BAD_SET_ID" }
    sets.forEach { set ->
        require(set.sessionId in sessionIdSet) { "MISSING_SESSION" }
        require(set.exerciseId in exerciseIdSet) { "MISSING_EXERCISE" }
    }
    val measurementIds = measurements.map { it.id }
    require(measurementIds.size == measurementIds.toSet().size) { "DUPLICATE_MEASUREMENT" }
    val legacyIds = legacyRecords.map { it.id }
    require(legacyIds.size == legacyIds.toSet().size) { "DUPLICATE_LEGACY" }
    val noteDays = dayNotes.map { it.dateEpochDay }
    require(noteDays.size == noteDays.toSet().size) { "DUPLICATE_DAY_NOTE" }
    require(dayNotes.all { it.message.isNotBlank() }) { "BLANK_DAY_NOTE" }
    val kindDays = dayKinds.map { it.dateEpochDay }
    require(kindDays.size == kindDays.toSet().size) { "DUPLICATE_DAY_KIND" }
    require(dayKinds.all { DayKind.fromStored(it.kind) != null }) { "BAD_DAY_KIND" }
    val gender = profile?.gender
    require(gender == null || Gender.fromStored(gender) != null) { "BAD_GENDER" }
    MuscleMapLogic.validateLinks(exerciseIds.toSet(), exerciseMuscles)
    val durationIds = exerciseDurations.map { it.id }
    require(durationIds.size == durationIds.toSet().size) { "DUPLICATE_EXERCISE_DURATION" }
    exerciseDurations.forEach { duration ->
        require(duration.sessionId in sessionIdSet) { "MISSING_SESSION" }
        require(duration.exerciseId in exerciseIdSet) { "MISSING_EXERCISE" }
        require(duration.durationMillis >= 0L) { "BAD_EXERCISE_DURATION" }
    }
    validateTimers()
    validateCardio()
    val avatar = avatarImage
    if (avatar is AvatarImageBackup.Jpeg) validateAvatarBytes(avatar.bytes)
}

/**
 * 有氧记录校验：查结构（主键、外键）与数值边界，不校验类型字符串——
 * 旧备份里的类型按 `TrackingType.fromStorage` 解释，未知值回落 STRENGTH，不算坏数据。
 *
 * 数值规则（与录入侧一致）：时长必填且必须 > 0；距离 / 组数 / 每组次数允许 null（= 没记录），
 * 非 null 时必须 > 0。0 表示「记了个空值」，不是「没记录」，因此一律拒绝，绝不把 0 转成 null。
 */
private fun GymLogSnapshot.validateCardio() {
    val exerciseIdSet = exercises.map { it.id }.toSet()
    val sessionIdSet = sessions.map { it.id }.toSet()
    require(cardioRecords.all { it.id.isNotBlank() }) { "BAD_CARDIO_ID" }
    val ids = cardioRecords.map { it.id }
    require(ids.size == ids.toSet().size) { "DUPLICATE_CARDIO" }
    require(cardioRecords.all { it.exerciseDraftId.isNotBlank() }) { "BAD_CARDIO_DRAFT_ID" }
    cardioRecords.forEach { row ->
        require(row.sessionId in sessionIdSet) { "MISSING_SESSION" }
        require(row.exerciseId in exerciseIdSet) { "MISSING_EXERCISE" }
        require(row.durationMillis > 0L) { "BAD_CARDIO_DURATION" }
        require(row.distanceMeters == null || row.distanceMeters > 0L) { "BAD_CARDIO_DISTANCE" }
        require(row.rounds == null || row.rounds > 0) { "BAD_CARDIO_ROUNDS" }
        require(row.repsPerRound == null || row.repsPerRound > 0) { "BAD_CARDIO_REPS" }
    }
}

private fun GymLogSnapshot.validateTimers() {
    val records = timerRecords
    val laps = timerLaps
    require((records == null) == (laps == null)) { "INCOMPLETE_TIMERS" }
    if (records == null || laps == null) return
    require(records.all { it.id.isNotBlank() }) { "BAD_TIMER_ID" }
    val recordIds = records.map { it.id }
    require(recordIds.size == recordIds.toSet().size) { "DUPLICATE_TIMER" }
    require(laps.all { it.id.isNotBlank() }) { "BAD_LAP_ID" }
    val lapIds = laps.map { it.id }
    require(lapIds.size == lapIds.toSet().size) { "DUPLICATE_LAP" }
    val recordIdSet = recordIds.toSet()
    laps.forEach { lap ->
        require(lap.recordId in recordIdSet) { "MISSING_TIMER" }
    }
    val lapKeys = laps.map { it.recordId to it.lapIndex }
    require(lapKeys.size == lapKeys.toSet().size) { "DUPLICATE_LAP_INDEX" }
}
