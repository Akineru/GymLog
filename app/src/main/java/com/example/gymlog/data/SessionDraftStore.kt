package com.example.gymlog.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class DraftSetSnapshot(
    val id: String,
    val mode: WeightMode,
    val normalKgText: String,
    val extraKgText: String,
    val repsText: String,
    val completed: Boolean,
    /** 配重片模式才有；旧草稿没有这些字段时按默认值读。 */
    val plateBarId: String = PlateBar.DEFAULT.name,
    /** 只有自定义杆才有意义。 */
    val plateBarCustomKg: Double = 0.0,
    val platePerSideKg: List<Double> = emptyList(),
)

/**
 * 有氧实例的录入值。距离始终是**整数米**，草稿读写不做 km 换算，
 * 避免多次往返产生精度漂移（界面上显示 km 时才临时换算）。
 */
data class DraftCardioSnapshot(
    val durationMillis: Long? = null,
    val distanceMeters: Long? = null,
    val rounds: Int? = null,
    val repsPerRound: Int? = null,
    val note: String? = null,
    /** 输入框原文（含未填完的状态，例如 "3." / 非法的 "3.5214"）；旧草稿缺键时为 null。 */
    val distanceText: String? = null,
    val roundsText: String? = null,
    val repsPerRoundText: String? = null,
    /** 右侧「完成」勾；旧草稿缺键按未完成处理。计时状态不存，恢复后一律暂停。 */
    val completed: Boolean? = null,
)

data class DraftExerciseSnapshot(
    val id: String,
    val exerciseId: String,
    /** 添加动作时冻结的训练类型；旧草稿缺键按力量处理。 */
    val trackingType: String = TrackingType.DEFAULT_STORAGE,
    val startedAtMillis: Long?,
    val completedAtMillis: Long?,
    val durationMillis: Long?,
    val sets: List<DraftSetSnapshot>,
    /** 显示顺序；v1 草稿缺键时按数组下标补齐。 */
    val sortOrder: Int = 0,
    /** 力量动作的分类快照；旧草稿为 null，不按当前分类伪造。 */
    val bodyCategoryIdSnapshot: String? = null,
    /** 有氧实例才有；力量实例为 null。 */
    val cardio: DraftCardioSnapshot? = null,
)

data class SessionDraftSnapshot(
    val draftKey: String,
    val sessionId: String?,
    val dateEpochDay: Long,
    val note: String,
    val totalElapsedMillis: Long,
    val timerRunning: Boolean,
    val savedAtEpochMillis: Long,
    val finishing: Boolean,
    val finishedDurationMillis: Long,
    val photoId: String?,
    val exercises: List<DraftExerciseSnapshot>,
)

/** v1 与 v2 同时存在且属于两场不同的训练，必须由用户明确选择保留哪一份。 */
data class DraftConflict(
    val legacyV1: SessionDraftSnapshot,
    val currentV2: SessionDraftSnapshot,
)

/**
 * [loadDetailed] 的结果。
 *
 * [snapshot] 是可以直接恢复的草稿（v2 优先，v2 不可用时退回 v1）；
 * [conflict] 非空表示发现两份不同训练的草稿，调用方必须先让用户选择；
 * [corruptV2] 表示 v2 文件存在但解析失败（文件不会被删除或覆盖，仅提示/留档）。
 */
data class SessionDraftLoad(
    val snapshot: SessionDraftSnapshot?,
    val conflict: DraftConflict? = null,
    val corruptV2: Boolean = false,
)

/**
 * A single, versioned JSON snapshot of the active workout draft.
 *
 * This is intentionally not part of the Room schema or the backup format. It only bridges
 * process death for the one draft that may currently be in progress.
 *
 * 版本策略：
 * - **v2** 写在 [FILE_NAME_V2]，包含实例 UUID、`sortOrder`、类型快照、分类快照与有氧录入值。
 * - **v1** 是旧文件 [FILE_NAME]，只读兼容：缺 `sortOrder` 用数组下标补，缺 `trackingType`
 *   按 STRENGTH，缺分类快照与有氧字段保持 null（不猜测、不伪造）。
 * - v2 优先；v1 只在没有可用 v2 时参与恢复。v2 写盘校验通过后，才把同一场训练的 v1 归档。
 * - v2 损坏时**原文件保留**，退回 v1；下次正常写 v2 前先把损坏文件改名留档，不直接覆盖。
 */
class SessionDraftStore(private val directory: File) {
    private val fileV1 = File(directory, FILE_NAME)
    private val fileV2 = File(directory, FILE_NAME_V2)
    private val tempV2 = File(directory, "$FILE_NAME_V2.tmp")
    private val archivedV1 = File(directory, FILE_NAME_V1_ARCHIVED)
    private val mutex = Mutex()

    /** 只要可以恢复的那一份；冲突时返回 v2（调用方应先用 [loadDetailed] 让用户裁决）。 */
    fun load(): SessionDraftSnapshot? = loadDetailed().snapshot

    fun loadDetailed(): SessionDraftLoad {
        val v2 = readV2()
        val v1 = readV1()
        val v2Ok = v2 as? Parsed.Ok
        val v1Ok = v1 as? Parsed.Ok
        val corruptV2 = v2 is Parsed.Corrupt
        return when {
            v2Ok != null && v1Ok != null && v2Ok.snapshot.draftKey != v1Ok.snapshot.draftKey ->
                SessionDraftLoad(
                    snapshot = v2Ok.snapshot,
                    conflict = DraftConflict(legacyV1 = v1Ok.snapshot, currentV2 = v2Ok.snapshot),
                    corruptV2 = corruptV2,
                )
            v2Ok != null -> SessionDraftLoad(snapshot = v2Ok.snapshot, corruptV2 = corruptV2)
            v1Ok != null -> SessionDraftLoad(snapshot = v1Ok.snapshot, corruptV2 = corruptV2)
            else -> SessionDraftLoad(snapshot = null, corruptV2 = corruptV2)
        }
    }

    /**
     * 写入 v2：临时文件 + fsync + rename，然后**读回校验**；校验成功才归档 v1。
     * 任一步失败都不会动已有的 v1，也不会留下半个 v2。
     */
    suspend fun save(snapshot: SessionDraftSnapshot) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                directory.mkdirs()
                // 损坏的 v2 先改名留档，避免正常写入直接把它覆盖掉
                if (readV2() is Parsed.Corrupt) {
                    val corrupt = File(directory, FILE_NAME_V2_CORRUPT)
                    corrupt.delete()
                    fileV2.renameTo(corrupt)
                }
                val text = snapshot.toJsonV2().toString()
                FileOutputStream(tempV2).use { stream ->
                    stream.write(text.toByteArray(Charsets.UTF_8))
                    stream.fd.sync()
                }
                if (!tempV2.renameTo(fileV2)) {
                    runCatching {
                        Files.move(
                            tempV2.toPath(),
                            fileV2.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE,
                        )
                    }.onFailure {
                        tempV2.copyTo(fileV2, overwrite = true)
                        tempV2.delete()
                    }
                }
                // 读回校验：拿不到同一份草稿就认为写入失败，保留 v1 供下次恢复
                val verified = runCatching { parseV2(fileV2.readText()) }.getOrNull()
                if (verified == null || verified.draftKey != snapshot.draftKey) {
                    throw IOException("draft v2 write not verified")
                }
                archiveV1IfSameDraft(snapshot.draftKey)
            }
        }
    }

    /**
     * 用户裁决冲突。[keepV2] = true 保留新格式（v2），否则保留旧格式（v1）并按 v2 重新写入。
     *
     * 返回裁决后应恢复的草稿；两份都不存在时返回 null。被放弃的一份改名留档，不直接删除。
     */
    suspend fun resolveConflict(keepV2: Boolean): SessionDraftSnapshot? {
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val v2 = (readV2() as? Parsed.Ok)?.snapshot
                val v1 = (readV1() as? Parsed.Ok)?.snapshot
                if (keepV2) {
                    // v2 不可用时不要动 v1，宁可继续读旧的
                    if (v2 == null) {
                        return@withLock v1
                    }
                    if (v1 != null && v1.draftKey != v2.draftKey) {
                        val target = File(directory, FILE_NAME_V1_DISCARDED)
                        target.delete()
                        fileV1.renameTo(target)
                    } else {
                        fileV1.delete()
                    }
                    v2
                } else {
                    if (v1 == null) {
                        v2
                    } else {
                        if (v2 != null) {
                            val target = File(directory, FILE_NAME_V2_DISCARDED)
                            target.delete()
                            fileV2.renameTo(target)
                        }
                        val text = v1.toJsonV2().toString()
                        FileOutputStream(tempV2).use { stream ->
                            stream.write(text.toByteArray(Charsets.UTF_8))
                            stream.fd.sync()
                        }
                        if (!tempV2.renameTo(fileV2)) {
                            tempV2.copyTo(fileV2, overwrite = true)
                            tempV2.delete()
                        }
                        fileV1.delete()
                        v1
                    }
                }
            }
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                fileV1.delete()
                fileV2.delete()
                tempV2.delete()
                archivedV1.delete()
            }
        }
    }

    /** v1 与当前 v2 是同一场训练时归档；不同（未裁决的冲突）一律不动，避免丢数据。 */
    private fun archiveV1IfSameDraft(draftKey: String) {
        if (!fileV1.exists()) return
        val legacy = readV1() as? Parsed.Ok ?: return
        if (legacy.snapshot.draftKey != draftKey) return
        archivedV1.delete()
        if (!fileV1.renameTo(archivedV1)) {
            fileV1.copyTo(archivedV1, overwrite = true)
            fileV1.delete()
        }
    }

    private fun readV1(): Parsed {
        if (!fileV1.exists()) return Parsed.Missing
        return runCatching {
            val root = JSONObject(fileV1.readText())
            if (root.optInt("schemaVersion", -1) != V1_SCHEMA_VERSION) return Parsed.Missing
            Parsed.Ok(parseV1(root))
        }.getOrElse { Parsed.Corrupt }
    }

    private fun readV2(): Parsed {
        if (!fileV2.exists()) return Parsed.Missing
        return runCatching { Parsed.Ok(parseV2(fileV2.readText())) }
            .getOrElse { Parsed.Corrupt }
    }

    private sealed interface Parsed {
        data object Missing : Parsed
        data object Corrupt : Parsed
        data class Ok(val snapshot: SessionDraftSnapshot) : Parsed
    }

    companion object {
        /** 旧格式（v1）文件名，仍在读，写入统一走 v2。 */
        const val FILE_NAME = "session_draft.json"
        const val FILE_NAME_V2 = "session_draft_v2.json"
        const val FILE_NAME_V1_ARCHIVED = "session_draft.v1.archived.json"
        const val FILE_NAME_V1_DISCARDED = "session_draft.v1.discarded.json"
        const val FILE_NAME_V2_DISCARDED = "session_draft_v2.discarded.json"
        const val FILE_NAME_V2_CORRUPT = "session_draft_v2.corrupt.json"

        /** 当前写入版本。 */
        const val SCHEMA_VERSION = 2
        /** 旧文件使用的版本号，只用于校验 v1 文件。 */
        const val V1_SCHEMA_VERSION = 1
    }
}

/** v2 序列化。 */
private fun SessionDraftSnapshot.toJsonV2(): JSONObject {
    return JSONObject()
        .put("schemaVersion", SessionDraftStore.SCHEMA_VERSION)
        .put("draftKey", draftKey)
        .putNullable("sessionId", sessionId)
        .put("dateEpochDay", dateEpochDay)
        .put("note", note)
        .put("totalElapsedMillis", totalElapsedMillis)
        .put("timerRunning", timerRunning)
        .put("savedAtEpochMillis", savedAtEpochMillis)
        .put("finishing", finishing)
        .put("finishedDurationMillis", finishedDurationMillis)
        .putNullable("photoId", photoId)
        .put("exercises", JSONArray().apply {
            exercises.forEach { put(it.toJsonV2()) }
        })
}

private fun DraftExerciseSnapshot.toJsonV2(): JSONObject {
    return JSONObject()
        .put("id", id)
        .put("exerciseId", exerciseId)
        .put("trackingType", trackingType)
        .put("sortOrder", sortOrder)
        .putNullable("bodyCategoryIdSnapshot", bodyCategoryIdSnapshot)
        .putNullable("startedAtMillis", startedAtMillis)
        .putNullable("completedAtMillis", completedAtMillis)
        .putNullable("durationMillis", durationMillis)
        .putNullable("cardio", cardio?.toJson())
        .put("sets", JSONArray().apply {
            sets.forEach { put(it.toJson()) }
        })
}

private fun DraftCardioSnapshot.toJson(): JSONObject {
    return JSONObject()
        .putNullable("durationMillis", durationMillis)
        .putNullable("distanceMeters", distanceMeters)
        .putNullable("rounds", rounds)
        .putNullable("repsPerRound", repsPerRound)
        .putNullable("note", note)
        // 原文单独存一份：恢复时输入框与保存前完全一致，不必从数值反推（3.5210 不会被改写成 3.521）
        .putNullable("distanceText", distanceText)
        .putNullable("roundsText", roundsText)
        .putNullable("repsPerRoundText", repsPerRoundText)
        .putNullable("completed", completed)
}

private fun DraftSetSnapshot.toJson(): JSONObject {
    return JSONObject()
        .put("id", id)
        .put("mode", mode.name)
        .put("normalKgText", normalKgText)
        .put("extraKgText", extraKgText)
        .put("repsText", repsText)
        .put("completed", completed)
        .put("plateBarId", plateBarId)
        // 旧版本（1.6.4 调试包）存的是杆重，多写一份不吃亏，老包读得回来
        .put("plateBarKg", PlateBar.kgOf(PlateBar.fromId(plateBarId), plateBarCustomKg))
        .put("plateBarCustomKg", plateBarCustomKg)
        .put("platePerSideKg", JSONArray(platePerSideKg))
}

private fun parseV2(text: String): SessionDraftSnapshot {
    val root = JSONObject(text)
    require(root.optInt("schemaVersion", -1) == SessionDraftStore.SCHEMA_VERSION) {
        "unsupported draft schema"
    }
    return parseCommon(root) { array ->
        array?.objects().orEmpty().mapIndexed { index, it -> it.toExerciseV2(index) }
    }
}

/** v1：缺 `sortOrder` 用数组下标，缺类型按 STRENGTH，分类快照与有氧保持 null。 */
private fun parseV1(root: JSONObject): SessionDraftSnapshot {
    return parseCommon(root) { array ->
        array?.objects().orEmpty().mapIndexed { index, it -> it.toExerciseV1(index) }
    }
}

private fun parseCommon(
    root: JSONObject,
    exercises: (JSONArray?) -> List<DraftExerciseSnapshot>,
): SessionDraftSnapshot {
    return SessionDraftSnapshot(
        draftKey = root.getString("draftKey"),
        sessionId = root.optStringOrNull("sessionId"),
        dateEpochDay = root.getLong("dateEpochDay"),
        note = root.optString("note"),
        totalElapsedMillis = root.optLong("totalElapsedMillis", 0L),
        timerRunning = root.optBoolean("timerRunning", false),
        savedAtEpochMillis = root.optLong("savedAtEpochMillis", 0L),
        finishing = root.optBoolean("finishing", false),
        finishedDurationMillis = root.optLong("finishedDurationMillis", 0L),
        photoId = root.optStringOrNull("photoId"),
        exercises = exercises(root.optJSONArray("exercises")),
    )
}

private fun JSONObject.toExerciseV2(index: Int): DraftExerciseSnapshot {
    return DraftExerciseSnapshot(
        id = getString("id"),
        exerciseId = getString("exerciseId"),
        trackingType = TrackingType.fromStorage(optString("trackingType")).storage,
        startedAtMillis = optLongOrNull("startedAtMillis"),
        completedAtMillis = optLongOrNull("completedAtMillis"),
        durationMillis = optLongOrNull("durationMillis"),
        sets = optJSONArray("sets")?.objects()?.map { it.toSetSnapshot() }.orEmpty(),
        sortOrder = optInt("sortOrder", index),
        bodyCategoryIdSnapshot = optStringOrNull("bodyCategoryIdSnapshot"),
        cardio = optJSONObject("cardio")?.toCardioSnapshot(),
    )
}

private fun JSONObject.toExerciseV1(index: Int): DraftExerciseSnapshot {
    return DraftExerciseSnapshot(
        id = getString("id"),
        exerciseId = getString("exerciseId"),
        trackingType = TrackingType.fromStorage(optString("trackingType")).storage,
        startedAtMillis = optLongOrNull("startedAtMillis"),
        completedAtMillis = optLongOrNull("completedAtMillis"),
        durationMillis = optLongOrNull("durationMillis"),
        sets = optJSONArray("sets")?.objects()?.map { it.toSetSnapshot() }.orEmpty(),
        // v1 没有顺序列：按数组顺序补齐，和旧版显示顺序一致
        sortOrder = index,
        bodyCategoryIdSnapshot = null,
        cardio = null,
    )
}

private fun JSONObject.toCardioSnapshot(): DraftCardioSnapshot {
    return DraftCardioSnapshot(
        durationMillis = optLongOrNull("durationMillis"),
        distanceMeters = optLongOrNull("distanceMeters"),
        rounds = optIntOrNull("rounds"),
        repsPerRound = optIntOrNull("repsPerRound"),
        note = optStringOrNull("note"),
        // 旧草稿没有原文：保持 null，由映射层按数值反推显示文本
        distanceText = optStringOrNull("distanceText"),
        roundsText = optStringOrNull("roundsText"),
        repsPerRoundText = optStringOrNull("repsPerRoundText"),
        // 缺键 = 旧草稿，按未完成处理（不猜）
        completed = if (has("completed") && !isNull("completed")) optBoolean("completed") else null,
    )
}

private fun JSONObject.toSetSnapshot(): DraftSetSnapshot {
    return DraftSetSnapshot(
        id = getString("id"),
        mode = WeightMode.valueOf(getString("mode")),
        normalKgText = optString("normalKgText"),
        extraKgText = optString("extraKgText"),
        repsText = optString("repsText"),
        completed = optBoolean("completed", false),
        plateBarId = if (has("plateBarId")) {
            PlateBar.fromId(optString("plateBarId")).name
        } else {
            // 老草稿只存了杆重：重量对得上某个杆型就用它（10 kg 归短杆），对不上落自定义杆
            val legacyKg = optDouble("plateBarKg", PlateBar.DEFAULT.kg)
            (PlateBar.matchKg(legacyKg) ?: PlateBar.CUSTOM).name
        },
        plateBarCustomKg = if (has("plateBarCustomKg")) {
            optDouble("plateBarCustomKg", 0.0)
        } else if (!has("plateBarId")) {
            val legacyKg = optDouble("plateBarKg", PlateBar.DEFAULT.kg)
            if (PlateBar.matchKg(legacyKg) == null) legacyKg else 0.0
        } else {
            0.0
        },
        platePerSideKg = optJSONArray("platePerSideKg")
            ?.let { array -> (0 until array.length()).map { array.optDouble(it, 0.0) } }
            .orEmpty(),
    )
}

private fun JSONObject.putNullable(key: String, value: Any?): JSONObject {
    return put(key, value ?: JSONObject.NULL)
}

private fun JSONObject.optStringOrNull(key: String): String? {
    if (isNull(key) || !has(key)) return null
    return optString(key).takeIf { it.isNotEmpty() }
}

private fun JSONObject.optLongOrNull(key: String): Long? {
    if (isNull(key) || !has(key)) return null
    return optLong(key)
}

private fun JSONObject.optIntOrNull(key: String): Int? {
    if (isNull(key) || !has(key)) return null
    return optInt(key)
}

private fun JSONArray.objects(): List<JSONObject> {
    return (0 until length()).mapNotNull { index -> optJSONObject(index) }
}
