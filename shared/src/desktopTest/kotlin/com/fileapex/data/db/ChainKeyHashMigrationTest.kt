package com.fileapex.data.db

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Schema 29 to 30: a chain record can carry the hash of the next key its author committed to. */
class ChainKeyHashMigrationTest {
    private fun run(c: SQLiteConnection, sql: String) = c.prepare(sql).use { it.step() }

    private fun rows(c: SQLiteConnection, sql: String): List<List<String>> = c.prepare(sql).use { s ->
        val out = mutableListOf<List<String>>()
        while (s.step()) out += (0 until s.getColumnCount()).map { if (s.isNull(it)) "null" else s.getText(it) }
        out
    }

    private fun schema29(file: File): SQLiteConnection {
        val seed = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        runBlocking { seed.membershipDao().storedMembers() }
        seed.close()
        val c = BundledSQLiteDriver().open(file.absolutePath)
        run(c, "ALTER TABLE membership_chain DROP COLUMN nextKeyHash")
        run(c, "PRAGMA user_version = 29")
        return c
    }

    private fun record(c: SQLiteConnection) =
        run(c, "INSERT INTO membership_chain VALUES ('h1', 1, '', 'GENESIS', 'mac', 'k', 'mac', 'k', 'pin', 'paired', 'sig')")

    @Test
    fun everyStoredRecordSurvivesWithAnEmptyHash() {
        val c = schema29(File.createTempFile("v29", ".db").also { it.deleteOnExit() })
        record(c)
        runBlocking { MIGRATION_29_30.migrate(c) }
        assertEquals(listOf(listOf("h1", "GENESIS", "")), rows(c, "SELECT hash, kind, nextKeyHash FROM membership_chain"))
    }

    @Test
    fun theDatabaseOpensThroughTheRegisteredMigrations() = runBlocking {
        val file = File.createTempFile("v29open", ".db").also { it.deleteOnExit() }
        val c = schema29(file)
        record(c)
        c.close()
        val db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver())
            .addMigrations(*rosterSafeMigrations()).build()
        try {
            assertEquals("", db.chainDao().all().single().nextKeyHash)
        } finally {
            db.close()
        }
    }
}
