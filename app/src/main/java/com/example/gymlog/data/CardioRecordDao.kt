package com.example.gymlog.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CardioRecordDao {
    @Query("SELECT * FROM cardio_records ORDER BY dateEpochDay ASC, sortOrder ASC")
    abstract fun observeAll(): Flow<List<CardioRecordEntity>>

    @Query(
        "SELECT * FROM cardio_records WHERE sessionId = :sessionId " +
            "ORDER BY sortOrder ASC, createdAt ASC",
    )
    abstract suspend fun forSession(sessionId: String): List<CardioRecordEntity>

    @Query("SELECT * FROM cardio_records")
    abstract suspend fun all(): List<CardioRecordEntity>

    /** 某个动作的全部有氧记录，日期倒序（动作详情「历史记录」用）。 */
    @Query(
        "SELECT * FROM cardio_records WHERE exerciseId = :exerciseId " +
            "ORDER BY dateEpochDay DESC, createdAt DESC",
    )
    abstract fun observeForExercise(exerciseId: String): Flow<List<CardioRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertAll(rows: List<CardioRecordEntity>)

    @Query("DELETE FROM cardio_records WHERE sessionId = :sessionId")
    abstract suspend fun deleteForSession(sessionId: String)

    @Query("DELETE FROM cardio_records")
    abstract suspend fun clearAll()

    @Transaction
    open suspend fun replaceForSession(sessionId: String, rows: List<CardioRecordEntity>) {
        deleteForSession(sessionId)
        if (rows.isNotEmpty()) {
            upsertAll(rows)
        }
    }
}
