package com.example.gymlog

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.gymlog.data.CardioTrackingCatalog
import com.example.gymlog.data.MIGRATION_27_28
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 27 → 28：旧库里已定稿的 8 条有氧动作要拿到新分类。
 * 用户自定义动作、其他数据集动作、历史记录都不动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration27To28Test {
    private fun v27(): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "m27.db"
        context.deleteDatabase(name)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(27) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE `exercises` (
                            `id` TEXT NOT NULL PRIMARY KEY,
                            `name` TEXT NOT NULL,
                            `trackingType` TEXT NOT NULL DEFAULT 'STRENGTH'
                        )
                        """.trimIndent(),
                    )
                    // 8 条待定稿：旧库里都还是 UNKNOWN
                    listOf(
                        "ds_3360", "ds_3221", "ds_3318", "ds_3655", "ds_3637",
                        "ds_3672", "ds_3671", "ds_3638",
                    ).forEach { id ->
                        db.execSQL(
                            "INSERT INTO `exercises` VALUES (?, ?, 'CARDIO_UNKNOWN')",
                            arrayOf(id, id),
                        )
                    }
                    db.execSQL("INSERT INTO `exercises` VALUES ('ds_2612','跳绳','CARDIO_CONTINUOUS')")
                    db.execSQL("INSERT INTO `exercises` VALUES ('custom_1','自定义','STRENGTH')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    private fun types(db: SupportSQLiteDatabase): Map<String, String> =
        db.query("SELECT id, trackingType FROM exercises").use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0), c.getString(1))
            }
        }

    @Test
    fun updatesOnlyTheEightReclassifiedActions() {
        val db = v27()
        MIGRATION_27_28.migrate(db)
        val after = types(db)

        // 8 条全部拿到 catalog 的最新分类
        listOf(
            "ds_3360", "ds_3221", "ds_3318", "ds_3655", "ds_3637",
            "ds_3672", "ds_3671", "ds_3638",
        ).forEach { id ->
            assertEquals(
                "$id 应等于当前 catalog 分类",
                CardioTrackingCatalog.typeForDatasetId(id)?.storage,
                after[id],
            )
        }
        assertEquals("CARDIO_CONTINUOUS", after["ds_2612"])
        assertEquals("STRENGTH", after["custom_1"])
        assertTrue(after.values.none { it == "CARDIO_UNKNOWN" })
        db.close()
    }

    @Test
    fun migrationIsIdempotent() {
        val db = v27()
        MIGRATION_27_28.migrate(db)
        val first = types(db)
        MIGRATION_27_28.migrate(db)
        assertEquals(first, types(db))
        db.close()
    }

    @Test
    fun reassertsFinalTypeEvenIfDatasetRowWasStale() {
        val db = v27()
        // 数据集动作按 id 无条件回到定稿值；自定义动作（不在名单里）永远不碰
        db.execSQL("UPDATE `exercises` SET `trackingType` = 'CARDIO_INTERVAL' WHERE `id` = 'ds_3360'")
        MIGRATION_27_28.migrate(db)
        val after = types(db)
        assertEquals("CARDIO_CONTINUOUS", after["ds_3360"])
        assertEquals("STRENGTH", after["custom_1"])
        db.close()
    }
}
