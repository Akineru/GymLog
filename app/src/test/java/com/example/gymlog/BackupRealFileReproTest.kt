package com.example.gymlog

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.BackupCodec
import com.example.gymlog.data.BackupRepository
import com.example.gymlog.data.ExerciseRepository
import com.example.gymlog.data.GymLogDatabase
import com.example.gymlog.data.ProfileAvatarStore
import com.example.gymlog.data.WorkoutRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 回归：旧版本导出的备份里预设肌群映射重复，必须仍能导入。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRealFileReproTest {
    @Test
    fun duplicatedPresetMuscleLinksInOldFileAreTolerated() = runTest {
        val file = File("C:/Users/75192/AppData/Local/Temp/gymlog_real_backup.json")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, GymLogDatabase::class.java)
            .allowMainThreadQueries().build()
        val repository = BackupRepository(
            database = db,
            backupDao = db.backupDao(),
            exerciseRepository = ExerciseRepository(db.exerciseDao(), db.exerciseMuscleDao()),
            workoutRepository = WorkoutRepository(db.sessionDao(), db.exerciseDao(), db.bodyRecordDao()),
            avatarStore = ProfileAvatarStore(context),
        )

        val decoded = BackupCodec.decode(file.readText(Charsets.UTF_8))
        println("REPRO decoded sessions=${decoded.sessions.size} links=${decoded.exerciseMuscles.size}")
        repository.importSnapshot(decoded)
        assertEquals(decoded.sessions.size, db.backupDao().allSessions().size)
        println("REPRO import OK")
        db.close()
    }
}
