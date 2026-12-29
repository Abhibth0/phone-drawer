package com.abhishek.phonedrawer

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abhishek.phonedrawer.core.database.AppDatabase
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1To2KeepsUserData() {
        val name = "migration-test"
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO favorites (`key`, name, isDirectory, pinned, addedAt) VALUES ('/storage/emulated/0/DCIM', 'DCIM', 1, 1, 5)")
            db.execSQL("INSERT INTO folder_styles (`key`, color, symbol, fileId) VALUES ('/storage/emulated/0/DCIM', -65536, 'STAR', '1:2')")
            db.execSQL("INSERT INTO trash_entries (id, name, originalPath, trashedPath, isDirectory, size, deletedAt) VALUES ('x', 'a.txt', '/a.txt', '/t/a.txt', 0, 9, 1)")
        }
        // Also validates the migrated schema against the exported version 2.
        helper.runMigrationsAndValidate(name, 2, true, AppDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT f.pinned, s.symbol, t.size FROM favorites f JOIN folder_styles s ON s.`key` = f.`key`, trash_entries t").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(1)
                assertThat(c.getString(1)).isEqualTo("STAR")
                assertThat(c.getLong(2)).isEqualTo(9)
            }
            db.execSQL("INSERT INTO file_tags (`key`, tag) VALUES ('/a', 'work')")
        }
    }
}
