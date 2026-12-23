package com.fileapex.data.db

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.data.db.seal.SealingSqliteDriver
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Schema 31 to 32: the pair secrets get a table of their own, sealed on disk. */
class PairSecretMigrationTest {
    private fun file() = File.createTempFile("v31", ".db").also { it.deleteOnExit() }

    private fun schema31(file: File) {
        val seed = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).build()
        runBlocking { seed.membershipDao().putMeta(MembershipMetaEntity("kept", "yes")) }
        seed.close()
        val c = BundledSQLiteDriver().open(file.absolutePath)
        listOf("DROP TABLE pair_secrets", "PRAGMA user_version = 31").forEach { sql -> c.prepare(sql).use { it.step() } }
        c.close()
    }

    @Test
    fun aVersion31FileOpensThroughTheRegisteredMigrationsAndKeepsItsRows() = runBlocking {
        val file = file()
        schema31(file)
        val db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).addMigrations(*rosterSafeMigrations()).build()
        try {
            assertEquals("yes", db.membershipDao().meta("kept"))
            assertEquals(emptyList<PairSecretEntity>(), db.pairSecretDao().of("phone"))
        } finally {
            db.close()
        }
    }

    @Test
    fun theRootAndTheOfferAreNeverOnDiskInTheClear() = runBlocking {
        val file = file()
        val sealer = FieldSealer(ByteArray(32) { 7 })
        val db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(SealingSqliteDriver(BundledSQLiteDriver(), { sealer })).build()
        db.pairSecretDao().insert(PairSecretEntity("phone", "00112233aabbccdd", "ROOTROOTROOT", "OFFEROFFER", "tag", PairSecretState.PENDING.name, 1L))
        assertEquals("ROOTROOTROOT", db.pairSecretDao().of("phone").single().root)
        db.close()
        val c = BundledSQLiteDriver().open(file.absolutePath)
        c.prepare("SELECT root, offer FROM pair_secrets").use { s ->
            assertTrue(s.step())
            for (i in 0..1) {
                assertTrue(s.getText(i).startsWith(FieldSealer.PREFIX))
                assertFalse(s.getText(i).contains("ROOT") || s.getText(i).contains("OFFER"))
            }
        }
        c.close()
    }
}
