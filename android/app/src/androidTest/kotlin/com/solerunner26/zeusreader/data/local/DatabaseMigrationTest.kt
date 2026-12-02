package com.solerunner26.zeusreader.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Validates every exported Room schema and migration hop on a real SQLite database. */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ZeusReaderDatabase::class.java,
        listOf(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate1To9() {
        helper.createDatabase(TEST_DB, 1).close()
        helper.runMigrationsAndValidate(
            TEST_DB,
            9,
            true,
            ZeusReaderDatabase.MIGRATION_1_2,
            ZeusReaderDatabase.MIGRATION_2_3,
            ZeusReaderDatabase.MIGRATION_3_4,
            ZeusReaderDatabase.MIGRATION_4_5,
            ZeusReaderDatabase.MIGRATION_5_6,
            ZeusReaderDatabase.MIGRATION_6_7,
            ZeusReaderDatabase.MIGRATION_7_8,
            ZeusReaderDatabase.MIGRATION_8_9
        ).close()
    }

    private companion object {
        const val TEST_DB = "zeusreader-migration-test.db"
    }
}
