package com.example.gymlog

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.MIGRATION_26_27
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration26To27Test {
    private fun legacy(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "m26.db"
        context.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE `exercises` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `name` TEXT NOT NULL,
                            `source` TEXT NOT NULL
                        )
                        """.trimIndent(),
                    )
                    db.execSQL("INSERT INTO `exercises` VALUES ('ds_2612','跳绳','EXERCISES_DATASET_ZH')")
                    db.execSQL("INSERT INTO `exercises` VALUES ('ds_3221','半 膝 弯曲 （男）','EXERCISES_DATASET_ZH')")
                    db.execSQL("INSERT INTO `exercises` VALUES ('custom_1','自定义','CUSTOM')")
                    // 真实 v26 库里这两张表一定存在；这里建空表，保持迁移行为与线上一致。
                    db.execSQL(
                        """
                        CREATE TABLE `workout_sets` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `sessionId` TEXT NOT NULL,
                            `exerciseId` TEXT NOT NULL,
                            `exerciseOrder` INTEGER NOT NULL,
                            `setIndex` INTEGER NOT NULL,
                            `weightMode` TEXT NOT NULL,
                            `weightKg` REAL,
                            `reps` INTEGER,
                            `note` TEXT,
                            `plateBarId` TEXT,
                            `plateBarCustomKg` REAL,
                            `platePerSideText` TEXT
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        """
                        CREATE TABLE `exercise_durations` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `sessionId` TEXT NOT NULL,
                            `exerciseId` TEXT NOT NULL,
                            `exerciseOrder` INTEGER NOT NULL,
                            `durationMillis` INTEGER NOT NULL,
                            `createdAt` INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    @Test
    fun addsTrackingTypeAndBackfillsCardio() {
        val db = legacy()
        MIGRATION_26_27.migrate(db)
        val columns = db.query("PRAGMA table_info(`exercises`)").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1)) }
        }
        assertTrue("trackingType" in columns)

        val types = db.query("SELECT id, trackingType FROM exercises ORDER BY id").use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0), c.getString(1))
            }
        }
        assertEquals("CARDIO_CONTINUOUS", types["ds_2612"])
        // 2026-11-29 用户定稿：半膝弯曲归间歇（迁移回填同样读 catalog 的最新分类）
        assertEquals("CARDIO_INTERVAL", types["ds_3221"])
        assertEquals("STRENGTH", types["custom_1"])
        db.close()
    }

    @Test
    fun migrationIsIdempotent() {
        val db = legacy()
        MIGRATION_26_27.migrate(db)
        MIGRATION_26_27.migrate(db)
        db.query("SELECT COUNT(*) FROM exercises").use { c ->
            c.moveToNext()
            assertEquals(3, c.getInt(0))
        }
        db.close()
    }

    /** v26 的训练子表：只含有 v26 当时存在的列。 */
    private fun legacyWithWorkoutData(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "m26w.db"
        context.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE `exercises` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `name` TEXT NOT NULL,
                            `bodyCategoryId` TEXT
                        )
                        """.trimIndent(),
                    )
                    db.execSQL("INSERT INTO `exercises` VALUES ('ex1','深蹲','body_legs')")
                    db.execSQL(
                        """
                        CREATE TABLE `workout_sessions` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `dateEpochDay` INTEGER NOT NULL,
                            `note` TEXT,
                            `createdAt` INTEGER NOT NULL,
                            `durationMillis` INTEGER NOT NULL DEFAULT 0
                        )
                        """.trimIndent(),
                    )
                    db.execSQL("INSERT INTO `workout_sessions` VALUES ('s1', 20000, NULL, 1, 6000)")
                    db.execSQL(
                        """
                        CREATE TABLE `workout_sets` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `sessionId` TEXT NOT NULL,
                            `exerciseId` TEXT NOT NULL,
                            `exerciseOrder` INTEGER NOT NULL,
                            `setIndex` INTEGER NOT NULL,
                            `weightMode` TEXT NOT NULL,
                            `weightKg` REAL,
                            `reps` INTEGER,
                            `note` TEXT,
                            `plateBarId` TEXT,
                            `plateBarCustomKg` REAL,
                            `platePerSideText` TEXT
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "INSERT INTO `workout_sets` VALUES ('set1','s1','ex1',0,1,'WEIGHTED',100.0,5,NULL,NULL,NULL,NULL)",
                    )
                    db.execSQL(
                        "INSERT INTO `workout_sets` VALUES ('set2','s1','ex1',1,1,'WEIGHTED',90.0,8,NULL,NULL,NULL,NULL)",
                    )
                    db.execSQL(
                        """
                        CREATE TABLE `exercise_durations` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `sessionId` TEXT NOT NULL,
                            `exerciseId` TEXT NOT NULL,
                            `exerciseOrder` INTEGER NOT NULL,
                            `durationMillis` INTEGER NOT NULL,
                            `createdAt` INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "INSERT INTO `exercise_durations` VALUES ('d1','s1','ex1',0,300000,2)",
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    @Test
    fun extendsWorkoutTablesAndCreatesCardioTable() {
        val db = legacyWithWorkoutData()
        MIGRATION_26_27.migrate(db)

        fun columns(table: String): Set<String> {
            return db.query("PRAGMA table_info(`$table`)").use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(1)) }
            }
        }

        assertTrue("exerciseDraftId" in columns("workout_sets"))
        assertTrue("sortOrder" in columns("workout_sets"))
        assertTrue("exerciseDraftId" in columns("exercise_durations"))
        assertTrue("bodyCategoryIdSnapshot" in columns("exercise_durations"))
        assertTrue("sortOrder" in columns("exercise_durations"))
        assertEquals(
            setOf(
                "id", "sessionId", "exerciseId", "exerciseNameSnapshot", "trackingTypeSnapshot",
                "exerciseDraftId", "dateEpochDay", "durationMillis", "distanceMeters", "rounds",
                "repsPerRound", "note", "sortOrder", "createdAt", "updatedAt",
            ),
            columns("cardio_records"),
        )

        // 旧行：UUID 与分类快照保持 null，不伪造；sortOrder 回填原 exerciseOrder。
        db.query(
            "SELECT id, exerciseOrder, sortOrder, exerciseDraftId, weightKg FROM workout_sets ORDER BY id",
        ).use { c ->
            val rows = buildList {
                while (c.moveToNext()) {
                    add(
                        listOf(
                            c.getString(0),
                            c.getInt(1).toString(),
                            c.getInt(2).toString(),
                            c.getString(3),
                            c.getDouble(4).toString(),
                        ),
                    )
                }
            }
            assertEquals(listOf("set1", "0", "0", null, "100.0"), rows[0])
            assertEquals(listOf("set2", "1", "1", null, "90.0"), rows[1])
        }
        db.query(
            "SELECT exerciseOrder, sortOrder, exerciseDraftId, bodyCategoryIdSnapshot, durationMillis " +
                "FROM exercise_durations",
        ).use { c ->
            assertTrue(c.moveToNext())
            assertEquals(0, c.getInt(0))
            assertEquals(0, c.getInt(1))
            assertTrue(c.isNull(2))
            assertTrue(c.isNull(3))
            assertEquals(300_000L, c.getLong(4))
        }

        // 索引与外键都在
        val indices = db.query("PRAGMA index_list(`cardio_records`)").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1)) }
        }
        assertTrue("index_cardio_records_sessionId" in indices)
        assertTrue("index_cardio_records_exerciseId" in indices)
        assertTrue("index_cardio_records_dateEpochDay" in indices)
        assertTrue("index_cardio_records_exerciseDraftId" in indices)
        val foreignKeys = db.query("PRAGMA foreign_key_list(`cardio_records`)").use { c ->
            buildList {
                while (c.moveToNext()) add(c.getString(2) to c.getString(6))
            }
        }
        assertTrue(foreignKeys.contains("workout_sessions" to "CASCADE"))
        assertTrue(foreignKeys.contains("exercises" to "RESTRICT"))
        db.close()
    }

    /**
     * `sortOrder` 只在首次加列时从 `exerciseOrder` 回填。重复执行迁移（例如包安装覆盖、
     * 迁移重跑）不得把用户或应用层已经写好的排序值改回去。
     */
    @Test
    fun repeatMigrationKeepsEditedSortOrder() {
        val db = legacyWithWorkoutData()
        MIGRATION_26_27.migrate(db)
        db.execSQL("UPDATE `workout_sets` SET `sortOrder` = 7 WHERE `id` = 'set1'")
        db.execSQL("UPDATE `exercise_durations` SET `sortOrder` = 9 WHERE `id` = 'd1'")

        MIGRATION_26_27.migrate(db)

        db.query("SELECT `sortOrder` FROM `workout_sets` WHERE `id` = 'set1'").use { c ->
            assertTrue(c.moveToNext())
            assertEquals(7, c.getInt(0))
            assertTrue("set1 不应出现重复行", !c.moveToNext())
        }
        db.query("SELECT `sortOrder` FROM `workout_sets` WHERE `id` = 'set2'").use { c ->
            assertTrue(c.moveToNext())
            assertEquals(1, c.getInt(0))
        }
        db.query("SELECT `sortOrder` FROM `exercise_durations` WHERE `id` = 'd1'").use { c ->
            assertTrue(c.moveToNext())
            assertEquals(9, c.getInt(0))
        }
        db.close()
    }

    @Test
    fun workoutExtensionIsIdempotent() {
        val db = legacyWithWorkoutData()
        MIGRATION_26_27.migrate(db)
        MIGRATION_26_27.migrate(db)
        db.query("SELECT COUNT(*) FROM workout_sets").use { c ->
            c.moveToNext()
            assertEquals(2, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM cardio_records").use { c ->
            c.moveToNext()
            assertEquals(0, c.getInt(0))
        }
        db.close()
    }
}
