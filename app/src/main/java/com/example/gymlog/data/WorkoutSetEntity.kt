package com.example.gymlog.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workout_sets",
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
data class WorkoutSetEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val setIndex: Int,
    val weightMode: String,
    val weightKg: Double?,
    val reps: Int?,
    val note: String?,
    /**
     * 配重片明细（只有 `weightMode = PLATE` 的组才有，其它模式一律 null）。
     *
     * 重量本身仍存在 [weightKg]（杆重 + 每侧片 × 2 的总重），这三列只负责「重新打开训练时
     * 还能看到插了什么片」。旧记录没有这几列，为 null 时由 `PlateLogic.barForTotal` 兜底。
     */
    val plateBarId: String? = null,
    val plateBarCustomKg: Double? = null,
    /** 每侧片子，见 [PlateLogic.encodePerSide]；空片或非配重片为 null。 */
    val platePerSideText: String? = null,
)
