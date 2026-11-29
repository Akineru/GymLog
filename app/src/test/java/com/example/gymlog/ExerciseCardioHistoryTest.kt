package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.BodyPart
import com.example.gymlog.data.CardioRecordEntity
import com.example.gymlog.data.EquipmentType
import com.example.gymlog.data.ExerciseEntity
import com.example.gymlog.data.GymLogDatabase
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import com.example.gymlog.data.WorkoutRepository
import com.example.gymlog.data.WorkoutSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 动作详情「历史记录」的有氧来源：按动作过滤、日期倒序，不混入别的动作。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExerciseCardioHistoryTest {
    private lateinit var db: GymLogDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, GymLogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WorkoutRepository(
            sessionDao = db.sessionDao(),
            exerciseDao = db.exerciseDao(),
            bodyRecordDao = db.bodyRecordDao(),
            exerciseDurationDao = db.exerciseDurationDao(),
            cardioRecordDao = db.cardioRecordDao(),
            database = db,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun cardioHistoryIsFilteredByExerciseAndNewestFirst() = runTest {
        db.exerciseDao().insertIgnore(
            listOf(
                exercise("ex-run", TrackingType.CARDIO_CONTINUOUS),
                exercise("ex-bike", TrackingType.CARDIO_CONTINUOUS),
            ),
        )
        listOf(20_780L, 20_782L, 20_781L).forEach { day ->
            db.sessionDao().upsertSession(
                WorkoutSessionEntity(id = "s-$day", dateEpochDay = day, note = null, createdAt = 1L),
            )
        }
        db.cardioRecordDao().upsertAll(
            listOf(
                cardio("c-780", "s-20780", "ex-run", 20_780L, 600_000L),
                cardio("c-782", "s-20782", "ex-run", 20_782L, 900_000L),
                cardio("c-781", "s-20781", "ex-bike", 20_781L, 1_200_000L),
            ),
        )

        val rows = repository.observeCardioForExercise("ex-run").first()
        assertEquals(listOf("c-782", "c-780"), rows.map { it.id })
        assertTrue(rows.all { it.exerciseId == "ex-run" })

        // 纯力量动作没有有氧历史，返回空流而不是报错
        assertEquals(emptyList<CardioRecordEntity>(), repository.observeCardioForExercise("ex-none").first())
    }

    private fun exercise(id: String, type: TrackingType) = ExerciseEntity(
        id = id,
        name = id,
        originalName = id,
        bodyPart = BodyPart.OTHER.name,
        equipmentType = EquipmentType.OTHER.name,
        weightMode = WeightMode.WEIGHTED.name,
        isCustom = true,
        aliases = null,
        createdAt = 0L,
        bodyCategoryId = "body_cardio",
        trackingType = type.storage,
    )

    private fun cardio(id: String, sessionId: String, exerciseId: String, day: Long, millis: Long) =
        CardioRecordEntity(
            id = id,
            sessionId = sessionId,
            exerciseId = exerciseId,
            exerciseNameSnapshot = exerciseId,
            trackingTypeSnapshot = TrackingType.CARDIO_CONTINUOUS.storage,
            exerciseDraftId = "draft-$id",
            dateEpochDay = day,
            durationMillis = millis,
            createdAt = day,
        )
}
