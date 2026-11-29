package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.ExerciseClassification
import com.example.gymlog.data.ExerciseRepository
import com.example.gymlog.data.TrackingType
import com.example.gymlog.data.WeightMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExerciseTrackingTypeTest {
    private lateinit var db: com.example.gymlog.data.GymLogDatabase
    private lateinit var repository: ExerciseRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, com.example.gymlog.data.GymLogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ExerciseRepository(db.exerciseDao(), db.exerciseMuscleDao())
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun customExerciseCanChooseAnyTrackingType() = runTest {
        TrackingType.entries.forEachIndexed { index, type ->
            val result = repository.addCustomExercise(
                name = "自定义$index",
                bodyCategory = ExerciseClassification.CHEST,
                equipmentCategory = ExerciseClassification.BODY_WEIGHT,
                weightMode = WeightMode.WEIGHTED,
                aliases = null,
                trackingType = type,
            )
            assertEquals(true, result.isSuccess)
        }
        val rows = db.exerciseDao().allExercises().filter { it.isCustom }
        assertEquals(4, rows.size)
        TrackingType.entries.forEach { type ->
            assertEquals(1, rows.count { TrackingType.fromStorage(it.trackingType) == type })
        }
    }

    @Test
    fun updateTrackingTypeDoesNotTouchOtherFields() = runTest {
        repository.addCustomExercise(
            name = "跑步自定义",
            bodyCategory = ExerciseClassification.CARDIO,
            equipmentCategory = ExerciseClassification.BODY_WEIGHT,
            weightMode = WeightMode.WEIGHTED,
            aliases = null,
            trackingType = TrackingType.CARDIO_CONTINUOUS,
        )
        val before = db.exerciseDao().allExercises().single { it.isCustom }
        repository.setTrackingType(before.id, TrackingType.CARDIO_INTERVAL)
        val after = db.exerciseDao().getById(before.id)!!
        assertEquals(TrackingType.CARDIO_INTERVAL.storage, after.trackingType)
        assertEquals(before.name, after.name)
        assertEquals(before.bodyCategoryId, after.bodyCategoryId)
        assertEquals(before.weightMode, after.weightMode)
    }

    @Test
    fun datasetFieldUpdateDoesNotOverwriteTrackingType() = runTest {
        repository.addCustomExercise(
            name = "保持类型",
            bodyCategory = ExerciseClassification.CARDIO,
            equipmentCategory = ExerciseClassification.BODY_WEIGHT,
            weightMode = WeightMode.WEIGHTED,
            aliases = null,
            trackingType = TrackingType.CARDIO_UNKNOWN,
        )
        val row = db.exerciseDao().allExercises().single { it.isCustom }
        db.exerciseDao().updateDatasetFields(
            id = row.id,
            name = "改过的名字",
            nameEn = null,
            bodyPart = "OTHER",
            equipmentType = "OTHER",
            equipmentDetail = null,
            bodyPartDetail = null,
            weightMode = "WEIGHTED",
            source = com.example.gymlog.data.ExerciseSource.CUSTOM,
            sourceId = null,
            bodyCategoryId = "body_cardio",
            equipmentCategoryId = "equipment_body_weight",
            classificationStatus = "MAPPED",
            classificationVersion = 1,
        )
        val after = db.exerciseDao().getById(row.id)!!
        assertEquals(TrackingType.CARDIO_UNKNOWN.storage, after.trackingType)
    }
}
