package com.example.gymlog.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "exercise_durations",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["exerciseId"]),
    ],
)
data class ExerciseDurationEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val durationMillis: Long,
    val createdAt: Long,
    /** 动作实例 UUID，与 `workout_sets` / `cardio_records` 共用；旧行为 null。 */
    val exerciseDraftId: String? = null,
    /**
     * 记录时的肌群分类快照（`exercises.bodyCategoryId`）。统计按它归类，之后动作分类再改
     * 也不会改写历史。旧行没有快照，保持 null，不按当前分类回填。
     */
    val bodyCategoryIdSnapshot: String? = null,
    /** 显示顺序，与 `workout_sets` / `cardio_records` 一致；旧行迁移时回填为 [exerciseOrder]。 */
    val sortOrder: Int = 0,
)
