package com.example.gymlog.ui.session

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.gymlog.data.BodyMeasurementEntity
import com.example.gymlog.data.BodyRecordRepository
import com.example.gymlog.data.CardioRecordEntity
import com.example.gymlog.data.DraftCardioSnapshot
import com.example.gymlog.data.DraftExerciseSnapshot
import com.example.gymlog.data.DraftSetSnapshot
import com.example.gymlog.data.ExerciseClassification
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.PhotoWallRepository
import com.example.gymlog.data.SessionDraftSnapshot
import com.example.gymlog.data.SessionDraftStore
import com.example.gymlog.data.SessionCardioDraft
import com.example.gymlog.data.SessionExerciseDraft
import com.example.gymlog.data.TimerAlarmScheduler
import com.example.gymlog.data.SessionSetDraft
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.RecordTemplate
import com.example.gymlog.data.TimerRecordRepository
import com.example.gymlog.data.PlateBar
import com.example.gymlog.data.PlateLogic
import com.example.gymlog.data.WeightLogic
import com.example.gymlog.data.WeightMode
import com.example.gymlog.data.WorkoutClockLogic
import com.example.gymlog.data.WorkoutRepository
import com.example.gymlog.data.WorkoutSessionEntity
import com.example.gymlog.data.WorkoutSetEntity
import com.example.gymlog.data.originalOrName
import com.example.gymlog.data.sortedGroupingBodyPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

data class DraftSetUi(
    val id: String,
    val mode: WeightMode,
    val normalKgText: String,
    val extraKgText: String,
    val repsText: String,
    val completed: Boolean = false,
    /** 配重片模式：杆的类型（或自定义杆重） + 每侧片子（从大到小）。别的模式不用这几个字段。 */
    val plateBar: PlateBar = PlateBar.DEFAULT,
    val plateBarCustomKg: Double = 0.0,
    val platePerSideKg: List<Double> = emptyList(),
)

/**
 * 有氧实例在草稿里的录入值。
 *
 * `*Text` 是输入框里的原文（用户可能填了 0 或暂时空着），后面三个数值是它的解析结果：
 * 空白与非法输入都解析成 null，0 / 负数原样保留，由 [CardioInputLogic.validate] 拦下，
 * 不会被偷偷当成「没记录」。
 */
data class DraftCardioUi(
    val durationMillis: Long? = null,
    val distanceMeters: Long? = null,
    val rounds: Int? = null,
    val repsPerRound: Int? = null,
    val note: String? = null,
    /** 距离输入框原文（km）；显示距离的模板才有意义。 */
    val distanceText: String = "",
    val roundsText: String = "",
    val repsPerRoundText: String = "",
    /** 计时状态：添加动作即开始，可暂停 / 继续；[durationMillis] 只记已结算的部分。 */
    val timerRunning: Boolean = false,
    val timerStartedAtElapsed: Long = 0L,
    /** 右侧「完成」勾：和力量组的完成勾同一个含义。 */
    val completed: Boolean = false,
)

data class DraftExerciseUi(
    val id: String,
    val exercise: ExerciseEntity,
    /** 添加动作时冻结的类型；改动作库类型不会覆盖它。 */
    val trackingType: TrackingType = TrackingType.STRENGTH,
    val sets: List<DraftSetUi>,
    val startedAtMillis: Long? = null,
    val completedAtMillis: Long? = null,
    val durationMillis: Long? = null,
    /** 添加/上次保存时的肌群分类快照；旧记录为 null，继续保持 null。 */
    val bodyCategoryIdSnapshot: String? = null,
    /** 有氧实例才有；力量实例为 null。 */
    val cardio: DraftCardioUi? = null,
)

data class SessionEditorUiState(
    val sessionId: String?,
    val dateEpochDay: Long,
    val note: String,
    val exercises: List<DraftExerciseUi>,
    val bodyWeightKg: Double = 0.0,
    val errorMessage: String? = null,
    val loading: Boolean = false,
    val totalElapsedMillis: Long = 0L,
    /** 总计时此刻是否在走。仅供通知等只读消费方使用，不改变计时语义。 */
    val totalTimerRunning: Boolean = false,
    val finishing: Boolean = false,
    val finishedDurationMillis: Long = 0L,
    val saving: Boolean = false,
    val photoId: String? = null,
    val photoBitmap: Bitmap? = null,
    val loadingPhoto: Boolean = false,
    val collapsedExerciseIds: Set<String> = emptySet(),
    /** 动作实例按训练类型分发的记录模板；力量模板保持原样。 */
    val templates: Map<String, RecordTemplate> = emptyMap(),
)

enum class WorkoutClockMode {
    TIMER,
    STOPWATCH,
}

data class WorkoutClockUi(
    val mode: WorkoutClockMode = WorkoutClockMode.TIMER,
    val running: Boolean = false,
    /**
     * 这一次配置是否真正启动过。
     *
     * 只用来区分「还没开始 / 已重置」与「暂停在初始值」——两者在 [displayMillis]
     * 上可能完全相同，光看数值无法区分。**不参与任何计时计算**：
     * 切模式 / 重置 / 重新设定时长归 false，暂停与继续都不改它。
     */
    val started: Boolean = false,
    val displayMillis: Long = WorkoutClockLogic.DEFAULT_TIMER_MILLIS,
    val timerDurationMillis: Long = WorkoutClockLogic.DEFAULT_TIMER_MILLIS,
)

@OptIn(FlowPreview::class)
class SessionEditorViewModel(
    private val repository: WorkoutRepository,
    private val bodyRecordRepository: BodyRecordRepository,
    private val existingSessionId: String?,
    initialDateEpochDay: Long? = null,
    private val photoWallRepository: PhotoWallRepository? = null,
    private val timerRecordRepository: TimerRecordRepository? = null,
    private val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
    private val draftStore: SessionDraftStore? = null,
    private val draftKey: String? = null,
    private val timerAlarmScheduler: TimerAlarmScheduler? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(
        SessionEditorUiState(
            sessionId = existingSessionId,
            dateEpochDay = initialDateEpochDay ?: LocalDate.now().toEpochDay(),
            note = "",
            exercises = emptyList(),
            loading = existingSessionId != null,
        ),
    )
    private val measurements = MutableStateFlow<List<BodyMeasurementEntity>>(emptyList())
    private val totalTick = MutableStateFlow(0)
    private val collapsedExerciseIds = MutableStateFlow<Set<String>>(emptySet())
    private val _clock = MutableStateFlow(WorkoutClockUi())
    val clock: StateFlow<WorkoutClockUi> = _clock
    private val _clockFinished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val clockFinished: SharedFlow<Unit> = _clockFinished.asSharedFlow()

    private var totalStartRealtime: Long? =
        if (existingSessionId == null) elapsedRealtime() else null
    private var totalAccumulatedMillis = 0L
    private var clockStartedAt: Long? = null
    private var clockBaseRemainingMillis = WorkoutClockLogic.DEFAULT_TIMER_MILLIS
    private var stopwatchAccumulatedMillis = 0L
    private var draftDirty = false
    private var snapshotLoaded = false
    private var snapshotEnabled = true

    val state: StateFlow<SessionEditorUiState> = combine(
        _state,
        measurements,
        totalTick,
        collapsedExerciseIds,
    ) { editor, rows, _, collapsed ->
        editor.copy(
            bodyWeightKg = WeightLogic.bodyWeightKg(rows, editor.dateEpochDay),
            totalElapsedMillis = if (editor.finishing) {
                editor.finishedDurationMillis
            } else {
                totalElapsed()
            },
            totalTimerRunning = !editor.finishing && totalStartRealtime != null,
            collapsedExerciseIds = collapsed,
            templates = editor.exercises.associate { it.id to RecordTemplate.forTrackingType(it.trackingType) },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = _state.value,
    )
    private val _exitAfterSave = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitAfterSave: SharedFlow<Unit> = _exitAfterSave

    init {
        viewModelScope.launch {
            bodyRecordRepository.observeMeasurements().collect { measurements.value = it }
        }
        if (existingSessionId != null) {
            viewModelScope.launch {
                val detail = repository.loadSession(existingSessionId)
                if (detail == null) {
                    _state.update {
                        it.copy(loading = false, errorMessage = "找不到这条训练记录")
                    }
                } else {
                    totalAccumulatedMillis = detail.session.durationMillis
                    val strengthIds = detail.exercises.mapNotNull { it.exerciseDraftId }.toSet()
                    val strengthItems = detail.exercises.map { item ->
                        val cardio = item.exerciseDraftId
                            ?.let { draftId -> detail.cardioRecords.firstOrNull { it.exerciseDraftId == draftId } }
                        DraftExerciseUi(
                            // 新记录沿用持久化的实例 UUID；旧记录没有 UUID，
                            // 这次编辑会被当成一次新的写入，分配新的实例身份。
                            id = item.exerciseDraftId ?: UUID.randomUUID().toString(),
                            exercise = item.exercise,
                            // 有 workout_sets 的动作就是力量记录。不能用动作库当前类型：
                            // 动作后来被改成有氧，也不能把历史力量数据重新解释成有氧。
                            trackingType = TrackingType.STRENGTH,
                            sets = item.sets.map { set -> set.toDraft() },
                            durationMillis = item.durationMillis,
                            bodyCategoryIdSnapshot = item.bodyCategoryIdSnapshot,
                            cardio = cardio?.let { row -> row.toDraftCardio() },
                        ) to item.sortOrder
                    }
                    val cardioItems = detail.cardioRecords
                        .filterNot { it.exerciseDraftId in strengthIds }
                        .mapNotNull { row ->
                            val exercise = repository.findExercise(row.exerciseId) ?: return@mapNotNull null
                            DraftExerciseUi(
                                id = row.exerciseDraftId,
                                exercise = exercise,
                                trackingType = TrackingType.fromStorage(row.trackingTypeSnapshot),
                                sets = emptyList(),
                                durationMillis = row.durationMillis,
                                cardio = row.toDraftCardio(),
                            ) to row.sortOrder
                        }
                    val ordered = (strengthItems + cardioItems)
                        .sortedWith(compareBy({ it.second }, { it.first.exercise.name }))
                        .map { it.first }
                    _state.update {
                        it.copy(
                            sessionId = detail.session.id,
                            dateEpochDay = detail.session.dateEpochDay,
                            note = detail.session.note.orEmpty(),
                            exercises = ordered,
                            loading = false,
                            finishedDurationMillis = detail.session.durationMillis,
                        )
                    }
                    totalTick.value++
                    restoreSnapshot()
                }
            }
        } else {
            viewModelScope.launch { restoreSnapshot() }
        }
        viewModelScope.launch {
            _state.debounce(350).collect {
                if (snapshotLoaded && draftDirty) persistSnapshot()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(100)
                if (totalStartRealtime != null) totalTick.value++
                tickClock()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(5_000)
                if (snapshotLoaded && draftDirty) persistSnapshot()
            }
        }
    }

    private suspend fun restoreSnapshot() {
        val store = draftStore
        val key = draftKey
        if (store == null || key == null) {
            snapshotLoaded = true
            return
        }
        val snapshot = withContext(Dispatchers.IO) { store.load() }
        if (snapshot == null || snapshot.draftKey != key) {
            snapshotLoaded = true
            return
        }
        val exercises = snapshot.exercises
            .sortedWith(compareBy({ it.sortOrder }))
            .mapNotNull { item ->
                val exercise = repository.findExercise(item.exerciseId) ?: return@mapNotNull null
                item.toDraftUi(exercise)
            }
        val nowEpoch = System.currentTimeMillis()
        val extraElapsed = if (snapshot.timerRunning && snapshot.savedAtEpochMillis > 0L) {
            (nowEpoch - snapshot.savedAtEpochMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        totalAccumulatedMillis = snapshot.totalElapsedMillis + extraElapsed
        totalStartRealtime = if (snapshot.timerRunning) elapsedRealtime() else null
        totalTick.value++
        _state.update {
            it.copy(
                sessionId = snapshot.sessionId ?: existingSessionId,
                dateEpochDay = snapshot.dateEpochDay,
                note = snapshot.note,
                exercises = exercises,
                loading = false,
                finishing = snapshot.finishing,
                finishedDurationMillis = snapshot.finishedDurationMillis,
                photoId = snapshot.photoId,
            )
        }
        snapshot.photoId?.let { photoId ->
            val bitmap = withContext(Dispatchers.IO) {
                photoWallRepository?.decode(photoId, preferEdited = false)
            }
            if (bitmap != null) {
                _state.update { it.copy(photoBitmap = bitmap) }
            }
        }
        draftDirty = true
        snapshotLoaded = true
        totalTick.value++
    }

    private suspend fun persistSnapshot() {
        if (!snapshotEnabled) return
        val store = draftStore ?: return
        val key = draftKey ?: return
        val current = _state.value
        if (current.loading || current.saving) return
        val snapshot = SessionDraftSnapshot(
            draftKey = key,
            sessionId = current.sessionId,
            dateEpochDay = current.dateEpochDay,
            note = current.note,
            totalElapsedMillis = totalElapsed(),
            timerRunning = totalStartRealtime != null && !current.finishing,
            savedAtEpochMillis = System.currentTimeMillis(),
            finishing = current.finishing,
            finishedDurationMillis = current.finishedDurationMillis,
            photoId = current.photoId,
            // 显示顺序即保存顺序；同一动作重复添加靠 id 区分，顺序不会合并
            exercises = current.exercises.mapIndexed { index, item -> item.toSnapshot(index) },
        )
        withContext(Dispatchers.IO) { runCatching { store.save(snapshot) } }
    }

    private fun markDraftDirty() {
        draftDirty = true
    }

    fun delete() {
        val id = existingSessionId ?: return
        snapshotEnabled = false
        draftDirty = false
        viewModelScope.launch {
            draftStore?.clear()
            repository.deleteSession(
                WorkoutSessionEntity(
                    id = id,
                    dateEpochDay = _state.value.dateEpochDay,
                    note = null,
                    createdAt = 0L,
                ),
            )
            timerRecordRepository?.deleteSessionDuration(id)
            _exitAfterSave.tryEmit(Unit)
        }
    }

    fun discardTraining() {
        val current = _state.value
        current.photoId?.let { photoWallRepository?.discardStaged(it) }
        totalStartRealtime = null
        clockStartedAt = null
        clockBaseRemainingMillis = WorkoutClockLogic.DEFAULT_TIMER_MILLIS
        stopwatchAccumulatedMillis = 0L
        timerAlarmScheduler?.cancel()
        timerAlarmScheduler?.cancelAlerts()
        _clock.value = WorkoutClockUi()
        snapshotEnabled = false
        draftDirty = false
        viewModelScope.launch { draftStore?.clear() }
        if (current.sessionId == null) {
            _exitAfterSave.tryEmit(Unit)
        } else {
            delete()
        }
    }

    fun onDateChange(epochDay: Long) {
        markDraftDirty()
        _state.update { it.copy(dateEpochDay = epochDay, errorMessage = null) }
    }

    fun onNoteChange(value: String) {
        markDraftDirty()
        _state.update { it.copy(note = value) }
    }

    fun finish() {
        if (_state.value.finishing) return
        val elapsed = totalElapsed()
        totalAccumulatedMillis = elapsed
        totalStartRealtime = null
        totalTick.value++
        markDraftDirty()
        _state.update {
            it.copy(
                finishing = true,
                finishedDurationMillis = elapsed,
                errorMessage = null,
            )
        }
    }

    fun cancelFinish() {
        markDraftDirty()
        _state.update { it.copy(finishing = false) }
        if (existingSessionId == null && totalStartRealtime == null) {
            totalStartRealtime = elapsedRealtime()
        }
    }

    fun addExercise(exercise: ExerciseEntity) {
        markDraftDirty()
        viewModelScope.launch {
            val type = TrackingType.fromStorage(exercise.trackingType)
            val fromHistory = if (type == TrackingType.STRENGTH) {
                repository.latestSetForExercise(exercise.id)?.toDraft()
            } else {
                null
            }
            _state.update { current ->
                val fromDraft = current.exercises
                    .lastOrNull { it.exercise.id == exercise.id }
                    ?.sets
                    ?.lastOrNull()
                val previous = fromDraft ?: fromHistory
                val mode = previous?.mode ?: WeightLogic.defaultModeForExercise(exercise)
                current.copy(
                    exercises = (current.exercises + DraftExerciseUi(
                        id = UUID.randomUUID().toString(),
                        exercise = exercise,
                        trackingType = type,
                        // 有氧不产生组行：空列表，保存时也不会被当成「没有完成组的力量动作」
                        sets = if (type == TrackingType.STRENGTH) listOf(newSet(mode, previous)) else emptyList(),
                        startedAtMillis = elapsedRealtime(),
                        bodyCategoryIdSnapshot = exercise.bodyCategoryId,
                        // 有氧添加即开始计时：用户从这一刻起就在练了，不用再点一下开始
                        cardio = if (type == TrackingType.STRENGTH) {
                            null
                        } else {
                            DraftCardioUi(
                                timerRunning = true,
                                timerStartedAtElapsed = elapsedRealtime(),
                            )
                        },
                    )).sortedGroupingBodyPart {
                        ExerciseClassification.exerciseGroupingKey(it.exercise)
                    },
                    errorMessage = null,
                )
            }
        }
    }

    fun removeExercise(draftId: String) {
        markDraftDirty()
        _state.update { current ->
            current.copy(exercises = current.exercises.filterNot { it.id == draftId })
        }
    }

    /** 有氧录入值统一入口：时长、距离原文、组数原文、每组次数原文、备注都走这里。 */
    fun updateCardio(draftId: String, transform: (DraftCardioUi) -> DraftCardioUi) {
        markDraftDirty()
        _state.update { current ->
            current.copy(
                exercises = current.exercises.map { item ->
                    if (item.id != draftId) {
                        item
                    } else {
                        val updated = transform(item.cardio ?: DraftCardioUi())
                        // 实例时长与有氧时长保持同一个值：草稿、保存回落、头部展示都读它
                        item.copy(
                            cardio = updated,
                            durationMillis = updated.durationMillis ?: item.durationMillis,
                        )
                    }
                },
                errorMessage = null,
            )
        }
    }

    fun setCardioDuration(draftId: String, durationMillis: Long) {
        val clamped = durationMillis.coerceIn(0L, MAX_CARDIO_DURATION_MILLIS)
        // 手改时长视为「重新计时」：先停表，避免旧的一段继续往里加
        updateCardio(draftId) {
            it.copy(durationMillis = clamped, timerRunning = false, timerStartedAtElapsed = 0L)
        }
    }

    /** 时间格左边的暂停 / 继续。 */
    fun toggleCardioTimer(draftId: String) {
        val now = elapsedRealtime()
        updateCardio(draftId) { cardio ->
            if (cardio.timerRunning) {
                CardioInputLogic.settle(cardio, now)
            } else {
                CardioInputLogic.resume(cardio, now)
            }
        }
    }

    /** 右侧「完成」勾：勾上先把表停下，取消勾不回退时长。 */
    fun toggleCardioCompleted(draftId: String) {
        val now = elapsedRealtime()
        updateCardio(draftId) { cardio ->
            if (cardio.completed) {
                cardio.copy(completed = false)
            } else {
                CardioInputLogic.settle(cardio, now).copy(completed = true)
            }
        }
    }

    fun onCardioDistanceChange(draftId: String, text: String) {
        // 只收数字与小数点：字母等非法字符在这一层就进不来
        val sanitized = CardioInputLogic.sanitizeDistanceInput(text)
        updateCardio(draftId) {
            it.copy(
                distanceText = sanitized,
                // 超过 3 位小数（3.5214）解析为 null，绝不四舍五入成 3521
                distanceMeters = CardioInputLogic.parseDistanceMeters(sanitized),
            )
        }
    }

    fun onCardioRoundsChange(draftId: String, text: String) {
        updateCardio(draftId) {
            it.copy(
                roundsText = text,
                rounds = CardioInputLogic.parseCount(text),
            )
        }
    }

    fun onCardioRepsChange(draftId: String, text: String) {
        updateCardio(draftId) {
            it.copy(
                repsPerRoundText = text,
                repsPerRound = CardioInputLogic.parseCount(text),
            )
        }
    }

    fun onCardioNoteChange(draftId: String, text: String) {
        updateCardio(draftId) { it.copy(note = text) }
    }

    fun addSet(exerciseDraftId: String) {
        markDraftDirty()
        _state.update { current ->
            current.copy(
                exercises = current.exercises.map { item ->
                    if (item.id != exerciseDraftId) {
                        item
                    } else {
                        val previous = item.sets.lastOrNull()
                        item.copy(sets = item.sets + newSet(previous?.mode ?: WeightMode.WEIGHTED, previous))
                    }
                },
            )
        }
    }

    fun removeSet(exerciseDraftId: String, setId: String) {
        markDraftDirty()
        _state.update { current ->
            current.copy(
                exercises = current.exercises.map { item ->
                    if (item.id != exerciseDraftId) {
                        item
                    } else {
                        item.copy(sets = item.sets.filterNot { it.id == setId })
                    }
                },
            )
        }
    }

    fun updateSet(exerciseDraftId: String, setId: String, transform: (DraftSetUi) -> DraftSetUi) {
        markDraftDirty()
        _state.update { current ->
            current.copy(
                exercises = current.exercises.map { item ->
                    if (item.id != exerciseDraftId) {
                        item
                    } else {
                        item.copy(sets = item.sets.map { set -> if (set.id == setId) transform(set) else set })
                    }
                },
                errorMessage = null,
            )
        }
    }

    fun toggleSetCompleted(exerciseDraftId: String, setId: String) {
        updateSet(exerciseDraftId, setId) { it.copy(completed = !it.completed) }
    }

    fun toggleExerciseCollapsed(exerciseDraftId: String) {
        collapsedExerciseIds.update { current ->
            if (exerciseDraftId in current) {
                current - exerciseDraftId
            } else {
                current + exerciseDraftId
            }
        }
    }

    fun finishExercise(exerciseDraftId: String) {
        val now = elapsedRealtime()
        markDraftDirty()
        _state.update { current ->
            current.copy(
                exercises = current.exercises.map { item ->
                    if (item.id != exerciseDraftId) {
                        item
                    } else {
                        val started = item.startedAtMillis
                        item.copy(
                            completedAtMillis = now,
                            durationMillis = started?.let { (now - it).coerceAtLeast(0L) }
                                ?: item.durationMillis,
                        )
                    }
                },
            )
        }
        collapsedExerciseIds.update { it + exerciseDraftId }
    }

    fun changeMode(exerciseDraftId: String, setId: String, mode: WeightMode) {
        updateSet(exerciseDraftId, setId) { set ->
            if (mode != WeightMode.PLATE) {
                set.copy(mode = mode)
            } else {
                // 还没插过片时，把用户刚填的重量当成总重反推杆型：填了 60 不会变成空杆 20。
                // 已经插过片就沿用那套「杆 + 片」，免得把明细冲掉。
                val typedTotal = when (set.mode) {
                    WeightMode.WEIGHTED, WeightMode.PLATE -> WeightLogic.parseKg(set.normalKgText)
                    WeightMode.BODYWEIGHT_PLUS -> WeightLogic.parseSignedKg(set.extraKgText)
                    WeightMode.BODYWEIGHT -> null
                }?.takeIf { it > 0.0 }
                val plate = if (set.platePerSideKg.isEmpty() && typedTotal != null) {
                    PlateLogic.barForTotal(typedTotal)
                } else {
                    set.plateBar to set.plateBarCustomKg
                }
                set.copy(
                    mode = mode,
                    plateBar = plate.first,
                    plateBarCustomKg = plate.second,
                    normalKgText = PlateLogic.totalText(
                        PlateBar.kgOf(plate.first, plate.second),
                        set.platePerSideKg,
                    ),
                )
            }
        }
    }

    /** 插片弹窗改动：杆 / 每侧片子变了就同步刷新该组的重量数字。 */
    fun updatePlates(
        exerciseDraftId: String,
        setId: String,
        bar: PlateBar,
        customBarKg: Double,
        perSideKg: List<Double>,
    ) {
        updateSet(exerciseDraftId, setId) { set ->
            set.copy(
                plateBar = bar,
                plateBarCustomKg = customBarKg,
                platePerSideKg = perSideKg,
                normalKgText = PlateLogic.totalText(
                    PlateBar.kgOf(bar, customBarKg),
                    perSideKg,
                ),
            )
        }
    }

    fun stagePhoto(uri: Uri) {
        val photos = photoWallRepository ?: return
        val previousPhotoId = _state.value.photoId
        markDraftDirty()
        _state.update { it.copy(loadingPhoto = true, errorMessage = null) }
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) { photos.stageImport(uri) }
            val bitmap = id?.let { withContext(Dispatchers.IO) { photos.decode(it, preferEdited = false) } }
            if (id == null || bitmap == null) {
                _state.update { it.copy(loadingPhoto = false, errorMessage = "没有读到照片") }
                return@launch
            }
            if (previousPhotoId != null && previousPhotoId != id) {
                photos.discardStaged(previousPhotoId)
            }
            _state.update { it.copy(photoId = id, photoBitmap = bitmap, loadingPhoto = false) }
        }
    }

    fun removePhoto() {
        val current = _state.value
        current.photoId?.let { photoWallRepository?.discardStaged(it) }
        markDraftDirty()
        _state.update { it.copy(photoId = null, photoBitmap = null) }
    }

    fun saveBodyWeight(weightKg: Double) {
        if (weightKg <= 0.0) return
        viewModelScope.launch {
            bodyRecordRepository.saveWeight(weightKg)
            repository.rebuildAllPersonalRecords()
        }
    }

    fun saveFinal() {
        // 存盘前把还在跑的秒停掉：写进库的时长必须是「停表那一刻」的值，
        // 同时让界面上看到的数字与库里一致（保存失败时也停在同一个值）
        val now = elapsedRealtime()
        _state.update { state ->
            state.copy(
                exercises = state.exercises.map { item ->
                    val cardio = item.cardio
                    if (cardio == null || !cardio.timerRunning) {
                        item
                    } else {
                        item.copy(
                            cardio = CardioInputLogic.settle(cardio, now),
                            durationMillis = CardioInputLogic.displayedMillis(cardio, now),
                        )
                    }
                },
            )
        }
        val current = _state.value
        if (current.saving) return
        val drafts = current.exercises.mapIndexedNotNull { index, item ->
            if (item.trackingType != TrackingType.STRENGTH) return@mapIndexedNotNull null
            val sets = item.sets.filter { it.completed }
            if (sets.isEmpty()) {
                null
            } else {
                SessionExerciseDraft(
                    exercise = item.exercise,
                    sets = sets.map { set ->
                        val isPlate = set.mode == WeightMode.PLATE
                        SessionSetDraft(
                            id = set.id,
                            mode = set.mode,
                            normalKgText = set.normalKgText,
                            extraKgText = set.extraKgText,
                            repsText = set.repsText,
                            plateBarId = if (isPlate) set.plateBar.name else null,
                            plateBarCustomKg = if (isPlate) set.plateBarCustomKg else null,
                            platePerSideKg = if (isPlate) set.platePerSideKg else emptyList(),
                        )
                    },
                    durationMillis = item.durationMillis,
                    exerciseDraftId = item.id,
                    sortOrder = index,
                    bodyCategoryIdSnapshot = item.bodyCategoryIdSnapshot,
                )
            }
        }
        // 有氧：先按模板逐条校验（时长必填 > 0，距离 / 组数 / 次数留空或 > 0），
        // 有一条不合法就整次不保存，绝不静默丢掉或把 0 当成没填。
        val cardioDrafts = ArrayList<SessionCardioDraft>()
        for ((index, item) in current.exercises.withIndex()) {
            if (item.trackingType == TrackingType.STRENGTH) continue
            val cardio = item.cardio ?: DraftCardioUi(durationMillis = item.durationMillis)
            val error = CardioInputLogic.validate(cardio, item.trackingType)
            if (error != null) {
                _state.update {
                    it.copy(errorMessage = "${item.exercise.originalOrName()}：$error")
                }
                return
            }
            val continuous = item.trackingType == TrackingType.CARDIO_CONTINUOUS
            cardioDrafts += SessionCardioDraft(
                exercise = item.exercise,
                trackingType = item.trackingType,
                durationMillis = requireNotNull(cardio.durationMillis),
                // 字段可见性与模板一致：持续型只收距离，间歇型 / 未确认型只收组数与每组次数
                distanceMeters = if (continuous) cardio.distanceMeters else null,
                rounds = if (continuous) null else cardio.rounds,
                repsPerRound = if (continuous) null else cardio.repsPerRound,
                note = cardio.note,
                exerciseDraftId = item.id,
                sortOrder = index,
            )
        }
        if (drafts.isEmpty() && cardioDrafts.isEmpty()) {
            _state.update { it.copy(errorMessage = "请至少勾选完成一组训练") }
            return
        }
        _state.update { it.copy(saving = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.saveSession(
                sessionId = current.sessionId,
                dateEpochDay = current.dateEpochDay,
                note = current.note,
                exercises = drafts,
                cardioRecords = cardioDrafts,
                durationMillis = current.finishedDurationMillis.takeIf { it > 0 }
                    ?: totalElapsed(),
            )
            if (result.isFailure) {
                _state.update {
                    it.copy(
                        saving = false,
                        errorMessage = messageFor(result.exceptionOrNull()?.message),
                    )
                }
                return@launch
            }
            val savedId = result.getOrNull()
            val savedDuration = current.finishedDurationMillis.takeIf { it > 0 }
                ?: totalElapsed()
            if (savedId != null) {
                if (savedDuration > 0) {
                    timerRecordRepository?.saveSessionDuration(
                        sessionId = savedId,
                        dateEpochDay = current.dateEpochDay,
                        durationMillis = savedDuration,
                    )
                } else {
                    timerRecordRepository?.deleteSessionDuration(savedId)
                }
            }
            _state.update { it.copy(sessionId = savedId) }
            val photos = photoWallRepository
            val photoId = current.photoId
            val bitmap = current.photoBitmap
            if (photos != null && photoId != null && bitmap != null) {
                val photoSaved = withContext(Dispatchers.IO) {
                    photos.saveNew(
                        id = photoId,
                        bitmap = bitmap,
                        dateEpochDay = current.dateEpochDay,
                        note = current.note,
                    )
                }
                if (!photoSaved) {
                    _state.update {
                        it.copy(
                            saving = false,
                            errorMessage = "训练已保存，但照片保存失败，可以再试一次",
                        )
                    }
                    return@launch
                }
            }
            snapshotEnabled = false
            draftDirty = false
            draftStore?.clear()
            _state.update { it.copy(saving = false) }
            _exitAfterSave.tryEmit(Unit)
        }
    }

    fun save() = saveFinal()

    /**
     * 应用内「定时器到点通知」开关变化时调用；不重启动计时。
     * 关闭会取消已排队的系统闹钟；重新打开会按当前剩余时间恢复提醒。
     */
    fun setCountdownAlertsEnabled(enabled: Boolean) {
        if (!enabled) {
            timerAlarmScheduler?.cancel()
            timerAlarmScheduler?.cancelAlerts()
            return
        }
        val current = _clock.value
        if (current.mode != WorkoutClockMode.TIMER || !current.running) return
        val started = clockStartedAt ?: return
        val elapsed = (elapsedRealtime() - started).coerceAtLeast(0L)
        val remaining = (clockBaseRemainingMillis - elapsed).coerceAtLeast(0L)
        if (remaining > 0L) timerAlarmScheduler?.scheduleCountdown(remaining)
    }

    fun setClockMode(mode: WorkoutClockMode) {
        if (_clock.value.mode == mode) return
        clockStartedAt = null
        timerAlarmScheduler?.cancel()
        clockBaseRemainingMillis = WorkoutClockLogic.DEFAULT_TIMER_MILLIS
        stopwatchAccumulatedMillis = 0L
        _clock.value = WorkoutClockUi(
            mode = mode,
            started = false,
            displayMillis = if (mode == WorkoutClockMode.TIMER) {
                WorkoutClockLogic.DEFAULT_TIMER_MILLIS
            } else {
                0L
            },
        )
    }

    fun toggleClock() {
        val current = _clock.value
        if (current.running) {
            clockBaseRemainingMillis = current.displayMillis
            stopwatchAccumulatedMillis = current.displayMillis
            clockStartedAt = null
            timerAlarmScheduler?.cancel()
            _clock.update { it.copy(running = false) }
            return
        }
        val display = if (current.mode == WorkoutClockMode.TIMER && current.displayMillis <= 0L) {
            current.timerDurationMillis
        } else {
            current.displayMillis
        }
        clockStartedAt = elapsedRealtime()
        clockBaseRemainingMillis = display
        stopwatchAccumulatedMillis = display
        // 只要真正开跑过就置位：之后暂停在初始值也能被认定为「已暂停」
        _clock.value = current.copy(running = true, started = true, displayMillis = display)
        if (current.mode == WorkoutClockMode.TIMER) {
            timerAlarmScheduler?.scheduleCountdown(display)
        }
    }

    fun resetClock() {
        clockStartedAt = null
        timerAlarmScheduler?.cancel()
        val timerDuration = _clock.value.timerDurationMillis
        _clock.update {
            it.copy(
                running = false,
                // 重置 = 回到这一档的初始状态，不再算「启动过」
                started = false,
                displayMillis = if (it.mode == WorkoutClockMode.TIMER) timerDuration else 0L,
            )
        }
    }

    fun adjustTimer(deltaMillis: Long) {
        val current = _clock.value
        if (current.mode != WorkoutClockMode.TIMER) return
        val adjusted = WorkoutClockLogic.adjustTimer(
            durationMillis = current.timerDurationMillis,
            displayMillis = current.displayMillis,
            deltaMillis = deltaMillis,
        )
        if (current.running) {
            clockStartedAt = elapsedRealtime()
            clockBaseRemainingMillis = adjusted.displayMillis
            timerAlarmScheduler?.scheduleCountdown(adjusted.displayMillis)
        }
        _clock.value = current.copy(
            displayMillis = adjusted.displayMillis,
            timerDurationMillis = adjusted.durationMillis,
            // 归零之后再调时长等于一次新配置：回到「未启动」，
            // 免得通知里显示「已歇 00:30 / 00:30 · 已暂停」这种没歇过的播报
            started = current.started && current.displayMillis > 0L,
        )
    }

    private fun tickClock() {
        val current = _clock.value
        if (!current.running) return
        val started = clockStartedAt ?: return
        val elapsed = (elapsedRealtime() - started).coerceAtLeast(0L)
        if (current.mode == WorkoutClockMode.TIMER) {
            val remaining = (clockBaseRemainingMillis - elapsed).coerceAtLeast(0L)
            _clock.update { it.copy(displayMillis = remaining) }
            if (remaining == 0L) {
                clockStartedAt = null
                // 不要在这里 cancel 系统闹钟：后台时前台 clockFinished 收集器
                // 不一定还活着，闹钟是唯一可靠的到点提醒来源。让它自己触发，
                // 前台和后台最多共用同一个 notification id，不会重复打扰。
                _clock.update { it.copy(running = false, displayMillis = 0L) }
                _clockFinished.tryEmit(Unit)
            }
        } else {
            _clock.update {
                it.copy(displayMillis = stopwatchAccumulatedMillis + elapsed)
            }
        }
    }

    fun pauseTotalTimer() {
        if (totalStartRealtime == null) return
        totalAccumulatedMillis = totalElapsed()
        totalStartRealtime = null
        totalTick.value++
        markDraftDirty()
    }

    fun resumeTotalTimer() {
        if (totalStartRealtime == null && !_state.value.finishing) {
            totalStartRealtime = elapsedRealtime()
            totalTick.value++
            markDraftDirty()
        }
    }

    fun setTotalDuration(durationMillis: Long) {
        totalAccumulatedMillis = durationMillis.coerceIn(0L, 86_399_000L)
        totalStartRealtime = elapsedRealtime()
        totalTick.value++
        markDraftDirty()
    }

    fun pauseClockForEdit() {
        val current = _clock.value
        if (!current.running) return
        clockBaseRemainingMillis = current.displayMillis
        stopwatchAccumulatedMillis = current.displayMillis
        clockStartedAt = null
        _clock.update { it.copy(running = false) }
    }

    fun setTimerDuration(durationMillis: Long) {
        val clamped = durationMillis.coerceIn(0L, 3_599_000L)
        clockStartedAt = null
        _clock.value = _clock.value.copy(
            mode = WorkoutClockMode.TIMER,
            running = false,
            // 换了新时长，等于一次新的配置：回到「未启动」
            started = false,
            displayMillis = clamped,
            timerDurationMillis = clamped,
        )
    }

    private fun totalElapsed(): Long {
        return totalAccumulatedMillis +
            (totalStartRealtime?.let { (elapsedRealtime() - it).coerceAtLeast(0L) } ?: 0L)
    }

    private fun newSet(mode: WeightMode, previous: DraftSetUi?): DraftSetUi {
        return DraftSetUi(
            id = UUID.randomUUID().toString(),
            mode = mode,
            normalKgText = previous?.normalKgText.orEmpty(),
            extraKgText = previous?.extraKgText.orEmpty(),
            repsText = previous?.repsText.orEmpty(),
            plateBar = previous?.plateBar ?: PlateBar.DEFAULT,
            plateBarCustomKg = previous?.plateBarCustomKg ?: 0.0,
            platePerSideKg = previous?.platePerSideKg.orEmpty(),
        )
    }

    private fun WorkoutSetEntity.toDraft(): DraftSetUi {
        val mode = WeightMode.fromStorage(weightMode)
        val kgText = weightKg?.let(WeightLogic::formatKg).orEmpty()
        // 新记录存了插片明细就直接还原；没有（本次更新之前的 PLATE 组）就按总重反推一个不会改值的杆
        val plate = if (mode == WeightMode.PLATE) {
            PlateBar.fromIdOrNull(plateBarId)?.let { it to (plateBarCustomKg ?: 0.0) }
                ?: PlateLogic.barForTotal(weightKg ?: 0.0)
        } else {
            PlateBar.DEFAULT to 0.0
        }
        return DraftSetUi(
            id = id,
            mode = mode,
            normalKgText = if (mode == WeightMode.WEIGHTED || mode == WeightMode.PLATE) kgText else "",
            extraKgText = if (mode == WeightMode.BODYWEIGHT_PLUS) kgText else "",
            repsText = reps?.toString().orEmpty(),
            completed = true,
            plateBar = plate.first,
            plateBarCustomKg = plate.second,
            platePerSideKg = if (mode == WeightMode.PLATE) {
                PlateLogic.decodePerSide(platePerSideText)
            } else {
                emptyList()
            },
        )
    }

    private fun CardioRecordEntity.toDraftCardio(): DraftCardioUi {
        return DraftCardioUi(
            durationMillis = durationMillis,
            distanceMeters = distanceMeters,
            rounds = rounds,
            repsPerRound = repsPerRound,
            note = note,
            distanceText = CardioInputLogic.formatDistanceText(distanceMeters),
            roundsText = rounds?.toString().orEmpty(),
            repsPerRoundText = repsPerRound?.toString().orEmpty(),
        )
    }

    private fun messageFor(code: String?): String {
        return when (code) {
            "NO_EXERCISES" -> "请至少添加一个训练动作"
            "NO_SETS" -> "每个动作至少需要一组数据"
            "WEIGHT_REQUIRED" -> "请填写普通重量，可输入小数"
            "EXTRA_WEIGHT_REQUIRED" -> "请填写负重，可为负数"
            "REPS_REQUIRED" -> "请填写次数"
            "BODYWEIGHT_HAS_KG" -> "自重组不能保存重量数字"
            "NO_TRAINING_CONTENT" -> "请至少完成一组训练或记录一次有氧"
            "BAD_CARDIO_DISTANCE" -> CardioInputLogic.DISTANCE_ERROR
            "BAD_CARDIO_ROUNDS" -> CardioInputLogic.ROUNDS_ERROR
            "BAD_CARDIO_REPS" -> CardioInputLogic.REPS_ERROR
            "BAD_CARDIO_DURATION" -> CardioInputLogic.DURATION_ERROR
            else -> "保存失败，请检查各组数据"
        }
    }

    companion object {
        /** 有氧时长上限：与时长滚轮一致（23:59:59）。 */
        private const val MAX_CARDIO_DURATION_MILLIS = 23L * 60 * 60 * 1000 + 59 * 60 * 1000 + 59_000L

        fun factory(
            repository: WorkoutRepository,
            bodyRecordRepository: BodyRecordRepository,
            sessionId: String?,
            initialDateEpochDay: Long? = null,
            photoWallRepository: PhotoWallRepository? = null,
            timerRecordRepository: TimerRecordRepository? = null,
            draftStore: SessionDraftStore? = null,
            draftKey: String? = null,
            timerAlarmScheduler: TimerAlarmScheduler? = null,
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SessionEditorViewModel(
                        repository = repository,
                        bodyRecordRepository = bodyRecordRepository,
                        existingSessionId = sessionId,
                        initialDateEpochDay = initialDateEpochDay,
                        photoWallRepository = photoWallRepository,
                        timerRecordRepository = timerRecordRepository,
                        draftStore = draftStore,
                        draftKey = draftKey,
                        timerAlarmScheduler = timerAlarmScheduler,
                    ) as T
                }
            }
        }
    }
}
