package com.fileapex.data.db

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class JoinTimeTest {
    private lateinit var db: FileApexDatabase

    @Before
    fun setUp() {
        val file = File.createTempFile("join", ".db").also { it.deleteOnExit() }
        db = Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(BundledSQLiteDriver()).addCallback(MembershipSchemaCallback()).build()
    }

    @After
    fun close() = db.close()

    @Test
    fun aDeviceJoinedWhenItFirstPairedWithAnyone() = runBlocking {
        db.membershipDao().putHold("mac", 9_000L, 1L)
        db.membershipDao().putHold("fold", 4_000L, 2L)
        assertEquals(4_000L, db.membershipDao().joinedAt())
    }

    @Test
    fun legacyMembersWithNoPairingTimeAreIgnored() = runBlocking {
        db.membershipDao().putHold("legacy", 0L, 0L)
        db.membershipDao().putHold("mac", 7_000L, 1L)
        assertEquals(7_000L, db.membershipDao().joinedAt())
    }

    @Test
    fun noPairingAtAllMeansTheJoinTimeIsUnknown() = runBlocking {
        assertEquals(0L, db.membershipDao().joinedAt())
    }
}
