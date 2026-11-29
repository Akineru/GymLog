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
    /**
     * 动作实例 UUID（添加动作时生成）。同一个动作在一次训练里加两次，靠它区分两个实例；
     * [exerciseOrder] 只表示当时的顺序，不再用于身份。
     *
     * 旧记录没有这个值：迁移时保持 null，不猜测、不生成——旧数据本来就没有实例身份。
     */
    val exerciseDraftId: String? = null,
    /** 与有氧记录共用的显示顺序；只影响排序。旧记录迁移时回填为 [exerciseOrder]。 */
    val sortOrder: Int = 0,
)
