package com.example.gymlog.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一次训练里的一个**有氧动作实例**。
 *
 * 有氧不写 `workout_sets`：力量容量、PR、负重模式解释都不该被有氧污染。同一次 Session 可以
 * 只有有氧、只有力量或两者混合，因此这张表与 `workout_sets` 是并列关系，靠 `sessionId` 挂到
 * 同一个 Session 上，靠 `exerciseDraftId` 与草稿中的动作实例一一对应。
 *
 * - [exerciseNameSnapshot] / [trackingTypeSnapshot]：记录当时的名字与类型。之后用户改动作库的
 *   名字或训练类型，历史记录不会被重新解释。
 * - [dateEpochDay]：冗余存训练日期，统计按日筛选不用每次 JOIN Session；Session 改期时同事务同步。
 * - [distanceMeters]：整数米。null = 没记录，和 0 米不是一回事。
 * - [rounds] / [repsPerRound]：间歇类有氧的组数 / 每组次数，null = 没记录。
 * - [sortOrder]：与力量实例共用的显示顺序，只决定顺序，不承担身份。
 */
@Entity(
    tableName = "cardio_records",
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
        Index(value = ["dateEpochDay"]),
        Index(value = ["exerciseDraftId"]),
    ],
)
data class CardioRecordEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseNameSnapshot: String,
    val trackingTypeSnapshot: String,
    /** 添加动作时生成的实例 UUID，必须非空；与草稿、时长表共用同一个值。 */
    val exerciseDraftId: String,
    val dateEpochDay: Long,
    val durationMillis: Long,
    val distanceMeters: Long? = null,
    val rounds: Int? = null,
    val repsPerRound: Int? = null,
    val note: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)
