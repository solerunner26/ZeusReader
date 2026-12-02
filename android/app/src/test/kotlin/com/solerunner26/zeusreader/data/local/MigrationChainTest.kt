package com.solerunner26.zeusreader.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class MigrationChainTest {

    @Test
    fun `migration chain is contiguous from 1 to current`() {
        val migrations = listOf(
            ZeusReaderDatabase.MIGRATION_1_2,
            ZeusReaderDatabase.MIGRATION_2_3,
            ZeusReaderDatabase.MIGRATION_3_4,
            ZeusReaderDatabase.MIGRATION_4_5,
            ZeusReaderDatabase.MIGRATION_5_6,
            ZeusReaderDatabase.MIGRATION_6_7,
            ZeusReaderDatabase.MIGRATION_7_8,
            ZeusReaderDatabase.MIGRATION_8_9
        )
        migrations.forEachIndexed { index, migration ->
            assertEquals(index + 1, migration.startVersion)
            assertEquals(index + 2, migration.endVersion)
        }
    }
}
