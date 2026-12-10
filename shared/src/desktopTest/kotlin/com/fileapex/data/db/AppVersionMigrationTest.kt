package com.fileapex.data.db

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Schema 28 to 29: the roster profile gains the real app version of a peer, and the paired devices view exposes it. */
class AppVersionMigrationTest {
    private fun run(c: SQLiteConnection, sql: String) = c.prepare(sql).use { it.step() }

    private fun rows(c: SQLiteConnection, sql: String): List<List<String>> = c.prepare(sql).use { s ->
        val out = mutableListOf<List<String>>()
        while (s.step()) out += (0 until s.getColumnCount()).map { if (s.isNull(it)) "null" else s.getText(it) }
        out
    }

    /** A file as the build before schema 29 left it: the profile without the column, the view as exported for 28. */
    private fun schema28(file: File): SQLiteConnection {
        val seed = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        runBlocking { seed.membershipDao().storedMembers() }
        seed.close()
        val c = BundledSQLiteDriver().open(file.absolutePath)
        val view = Json.parseToJsonElement(File("schemas/com.fileapex.data.db.FileApexDatabase/28.json").readText())
            .jsonObject.getValue("database").jsonObject.getValue("views").jsonArray.map { it.jsonObject }
            .first { it.getValue("viewName").jsonPrimitive.content == "paired_devices_view" }
        run(c, "DROP VIEW IF EXISTS paired_devices_view")
        run(c, "ALTER TABLE member_profiles DROP COLUMN appVersion")
        run(c, "ALTER TABLE membership_chain DROP COLUMN nextKeyHash")
        run(c, view.getValue("createSql").jsonPrimitive.content.replace("\${VIEW_NAME}", "paired_devices_view"))
        run(c, "PRAGMA user_version = 28")
        return c
    }

    private fun profile(c: SQLiteConnection, id: String) = run(
        c, "INSERT INTO member_profiles VALUES ('$id', 'name-$id', '10.0.0.5', 8080, '', '', 0, '/', 'docker', 0, '', '', '', '', '[]', 0, NULL, NULL, 0, '', NULL, NULL, 0, '', '', '', '')"
    )

    @Test
    fun everyProfileSurvivesWithAnEmptyVersionAndTheViewShowsTheColumn() {
        val file = File.createTempFile("v28", ".db").also { it.deleteOnExit() }
        val c = schema28(file)
        profile(c, "omv")
        runBlocking { MIGRATION_28_29.migrate(c) }
        assertEquals(listOf(listOf("omv", "docker", "")), rows(c, "SELECT deviceId, clientVersion, appVersion FROM member_profiles"))
        assertEquals(listOf("appVersion"), rows(c, "SELECT name FROM pragma_table_info('paired_devices_view') WHERE name = 'appVersion'").map { it[0] })
    }

    @Test
    fun theDatabaseOpensThroughTheRegisteredMigrations() = runBlocking {
        val file = File.createTempFile("v28open", ".db").also { it.deleteOnExit() }
        val c = schema28(file)
        profile(c, "omv")
        c.close()
        val db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver())
            .addMigrations(*com.fileapex.data.db.rosterSafeMigrations()).build()
        try {
            assertEquals("", db.deviceDao().getAllDevicesIncludingTombstonesUnordered().firstOrNull { it.deviceId == "omv" }?.appVersion ?: "")
        } finally {
            db.close()
        }
    }
}
