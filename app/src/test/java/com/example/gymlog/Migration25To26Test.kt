package com.example.gymlog

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.MIGRATION_25_26
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v25 → v26 迁移：`workout_sets` 加配重片明细三列。
 *
 * 只加可空列：旧组的所有数值（含总重量）必须一字不改，新旧列读出来是 null，
 * 由 `PlateLogic.barForTotal` 在界面上兜底。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration25To26Test {

    private fun openLegacyDatabase(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(25) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE `workout_sets` (
                            `id` TEXT NOT NULL,
                            `sessionId` TEXT NOT NULL,
                            `exerciseId` TEXT NOT NULL,
                            `exerciseOrder` INTEGER NOT NULL,
                            `setIndex` INTEGER NOT NULL,
                            `weightMode` TEXT NOT NULL,
                            `weightKg` REAL,
                            `reps` INTEGER,
                            `note` TEXT,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "INSERT INTO `workout_sets` VALUES ('s1','sess','curl',0,1,'WEIGHTED',60.0,10,'旧备注')",
                    )
                    db.execSQL(
                        "INSERT INTO `workout_sets` VALUES ('s2','sess','squat',1,1,'BODYWEIGHT',NULL,12,NULL)",
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    @Test
    fun addsPlateColumnsAndKeepsOldRows() {
        val db = openLegacyDatabase()
        MIGRATION_25_26.migrate(db)

        val columns = db.query("PRAGMA table_info(`workout_sets`)").use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(1))
            }
        }
        assertTrue("缺少 plateBarId", "plateBarId" in columns)
        assertTrue("缺少 plateBarCustomKg", "plateBarCustomKg" in columns)
        assertTrue("缺少 platePerSideText", "platePerSideText" in columns)

        db.query(
            "SELECT id, weightMode, weightKg, reps, note, plateBarId, plateBarCustomKg, " +
                "platePerSideText FROM `workout_sets` ORDER BY id",
        ).use { cursor ->
            assertEquals(2, cursor.count)

            assertTrue(cursor.moveToNext())
            assertEquals("s1", cursor.getString(0))
            assertEquals("WEIGHTED", cursor.getString(1))
            assertEquals(60.0, cursor.getDouble(2), 0.0)
            assertEquals(10, cursor.getInt(3))
            assertEquals("旧备注", cursor.getString(4))
            assertNull(cursor.getString(5))
            assertTrue(cursor.isNull(6))
            assertNull(cursor.getString(7))

            assertTrue(cursor.moveToNext())
            assertEquals("s2", cursor.getString(0))
            assertEquals("BODYWEIGHT", cursor.getString(1))
            assertTrue(cursor.isNull(2))
            assertEquals(12, cursor.getInt(3))
        }
    }

    @Test
    fun migrationIsSafeToRunTwice() {
        val db = openLegacyDatabase()
        MIGRATION_25_26.migrate(db)
        MIGRATION_25_26.migrate(db)
        db.query("SELECT COUNT(*) FROM `workout_sets`").use { cursor ->
            cursor.moveToNext()
            assertEquals(2, cursor.getInt(0))
        }
    }
}
