package com.example.gymlog.ui.session

import com.example.gymlog.data.DraftCardioSnapshot
import com.example.gymlog.data.DraftExerciseSnapshot
import com.example.gymlog.data.DraftSetSnapshot
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.PlateBar
import com.example.gymlog.data.TrackingType

/**
 * 草稿快照 ⇄ 编辑页状态 的唯一映射。抽出来是为了让「恢复后类型不串、旧草稿不伪造快照」
 * 这类规则能被单测直接验证，不用起整个 ViewModel。
 */

/** 快照 → 编辑态。类型与分类快照一律取快照里的值，不看动作库当前分类/类型。 */
internal fun DraftExerciseSnapshot.toDraftUi(exercise: ExerciseEntity): DraftExerciseUi {
    val type = TrackingType.fromStorage(trackingType)
    return DraftExerciseUi(
        id = id,
        exercise = exercise,
        // 添加动作时冻结的类型：动作库后来改成什么，恢复出的实例都不跟着变
        trackingType = type,
        sets = sets.map { it.toDraftUi() },
        startedAtMillis = startedAtMillis,
        completedAtMillis = completedAtMillis,
        durationMillis = durationMillis,
        // 旧草稿没有分类快照就保持 null，不按当前分类回填
        bodyCategoryIdSnapshot = bodyCategoryIdSnapshot,
        cardio = cardio?.toDraftUi() ?: if (type != TrackingType.STRENGTH) {
            // v1 草稿没有有氧字段：只沿用实例时长，其余留空
            DraftCardioUi(durationMillis = durationMillis)
        } else {
            null
        },
    )
}

/**
 * 编辑态 → 快照。[sortOrder] 取当前显示顺序，实例身份只看 [DraftExerciseUi.id]。
 *
 * [nowElapsed] 用于把「还在走的计时」结算成快照里的时长：草稿只存已累计的值，
 * 恢复后一律是暂停态（进程重启不该凭空多算时间）。
 */
internal fun DraftExerciseUi.toSnapshot(sortOrder: Int, nowElapsed: Long = 0L): DraftExerciseSnapshot {
    return DraftExerciseSnapshot(
        id = id,
        exerciseId = exercise.id,
        trackingType = trackingType.storage,
        startedAtMillis = startedAtMillis,
        completedAtMillis = completedAtMillis,
        durationMillis = durationMillis,
        sortOrder = sortOrder,
        bodyCategoryIdSnapshot = bodyCategoryIdSnapshot,
        cardio = cardio?.let { CardioInputLogic.settle(it, nowElapsed).toSnapshot() },
        sets = sets.map { it.toSnapshot() },
    )
}

private fun DraftSetSnapshot.toDraftUi(): DraftSetUi {
    return DraftSetUi(
        id = id,
        mode = mode,
        normalKgText = normalKgText,
        extraKgText = extraKgText,
        repsText = repsText,
        completed = completed,
        plateBar = PlateBar.fromId(plateBarId),
        plateBarCustomKg = plateBarCustomKg,
        platePerSideKg = platePerSideKg,
    )
}

private fun DraftSetUi.toSnapshot(): DraftSetSnapshot {
    return DraftSetSnapshot(
        id = id,
        mode = mode,
        normalKgText = normalKgText,
        extraKgText = extraKgText,
        repsText = repsText,
        completed = completed,
        plateBarId = plateBar.name,
        plateBarCustomKg = plateBarCustomKg,
        platePerSideKg = platePerSideKg,
    )
}

private fun DraftCardioSnapshot.toDraftUi(): DraftCardioUi {
    return DraftCardioUi(
        durationMillis = durationMillis,
        distanceMeters = distanceMeters,
        rounds = rounds,
        repsPerRound = repsPerRound,
        note = note,
        // 原文优先：草稿里存了输入框原文就原样还原（含 "3." 这种没填完的状态）；
        // 旧草稿缺键时才按数值反推
        distanceText = distanceText ?: CardioInputLogic.formatDistanceText(distanceMeters),
        roundsText = roundsText ?: rounds?.toString().orEmpty(),
        repsPerRoundText = repsPerRoundText ?: repsPerRound?.toString().orEmpty(),
        // 计时永远是暂停态恢复：不跨进程继续走
        timerRunning = false,
        completed = completed ?: false,
    )
}

private fun DraftCardioUi.toSnapshot(): DraftCardioSnapshot {
    // 距离原样存整数米，不做 km 换算；原文一并存，恢复后输入框与保存前一致
    return DraftCardioSnapshot(
        durationMillis = durationMillis,
        distanceMeters = distanceMeters,
        rounds = rounds,
        repsPerRound = repsPerRound,
        note = note,
        distanceText = distanceText,
        roundsText = roundsText,
        repsPerRoundText = repsPerRoundText,
        completed = completed,
    )
}
