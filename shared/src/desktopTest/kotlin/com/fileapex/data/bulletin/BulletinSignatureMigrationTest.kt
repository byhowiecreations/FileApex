package com.fileapex.data.bulletin

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.MIGRATION_30_31
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinSignatureMigrationTest {
    @Test
    fun migrationCreatesTheSignatureTableAndKeepsRowsKeyedByTypeAndId() = runBlocking {
        val file = File.createTempFile("fileapex-bulletin-signatures", ".db")
        file.deleteOnExit()
        val connection = BundledSQLiteDriver().open(file.absolutePath)
        MIGRATION_30_31.migrate(connection)
        connection.prepare("INSERT INTO `bulletin_signatures` VALUES (0, 'm1', 'key', 'sig')").use { it.step() }
        connection.prepare("INSERT INTO `bulletin_signatures` VALUES (2, 'm1', 'key2', 'sig2')").use { it.step() }
        connection.prepare("SELECT COUNT(*) FROM `bulletin_signatures` WHERE `payloadId` = 'm1'").use { s ->
            assertTrue(s.step())
            assertEquals(2L, s.getLong(0))
        }
        connection.close()
    }
}
