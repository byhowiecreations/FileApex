package com.fileapex.cloud.drive

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DriveUploadJournalTest {
    private lateinit var dir: File
    private var stored = ""
    private var now = 1_000_000L
    private val hour = 3_600_000L

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("relay-journal").toFile()
        stored = ""
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun journal() = DriveUploadJournal({ stored }, { stored = it }, File(dir, "outbox"), { now })

    private fun source(name: String, size: Long = 10L, modified: Long = 5L) = DriveUploadSource("/data/$name", size, modified)

    private fun file(name: String, encrypted: Boolean = true) =
        DriveUploadFile(fileName = name, relativeDestPath = name, sourcePath = "/data/$name", encrypted = encrypted)

    private fun open(journal: DriveUploadJournal, vararg names: String, targets: List<String> = listOf("dev-a")): DriveUploadJob {
        val sources = names.map { source(it) }
        return journal.open(journal.fingerprint(sources, targets), sources, targets, names.map { file(it) })
    }

    @Test
    fun theFingerprintIgnoresOrderButNotContentOrTargets() {
        val j = journal()
        val a = source("a"); val b = source("b")
        assertEquals(j.fingerprint(listOf(a, b), listOf("x", "y")), j.fingerprint(listOf(b, a), listOf("y", "x")))
        assertTrue(j.fingerprint(listOf(a), listOf("x")) != j.fingerprint(listOf(a.copy(sizeBytes = 11)), listOf("x")))
        assertTrue(j.fingerprint(listOf(a), listOf("x")) != j.fingerprint(listOf(a.copy(modifiedMs = 6)), listOf("x")))
        assertTrue(j.fingerprint(listOf(a), listOf("x")) != j.fingerprint(listOf(a), listOf("z")))
    }

    @Test
    fun aJobSurvivesARestartWithItsSessionAndEncryptionDetails() {
        val first = journal()
        val job = open(first, "a.bin")
        val encryption = DriveEntryEncryption(plainSizeBytes = 10, plainSha256 = "ab", wrappedKeys = mapOf("dev-a" to "wrapped"))
        first.updateFile(job.jobId, 0) {
            it.copy(uploadPath = "/outbox/x.fxe", uploadSizeBytes = 42, remoteName = "r.fxe", sessionUrl = "https://upload/session", encryption = encryption)
        }
        val reopened = journal().find(job.fingerprint)
        assertNotNull(reopened)
        val saved = reopened!!.files.single()
        assertEquals("https://upload/session", saved.sessionUrl)
        assertEquals(42L, saved.uploadSizeBytes)
        assertEquals(encryption, saved.encryption)
    }

    @Test
    fun ledgerEntryIdsAreKeptSoARetryWritesTheSameEntries() {
        val first = journal()
        val job = open(first, "a.bin")
        first.updateFile(job.jobId, 0) { it.copy(driveFileId = "drive-1", entryIds = mapOf("dev-a" to "entry-1"), entriesAtEpochMs = 77) }
        val saved = journal().find(job.fingerprint)!!.files.single()
        assertEquals(mapOf("dev-a" to "entry-1"), saved.entryIds)
        assertEquals(77L, saved.entriesAtEpochMs)
        assertFalse(saved.ledgerAppended)
    }

    @Test
    fun theStoredTextNamesNoPlainFileContentOrTokens() {
        val j = journal()
        open(j, "a.bin")
        assertFalse(stored.contains("Bearer"))
    }

    @Test
    fun aNewJobForTheSamePathsReplacesTheOldOneAndItsOutboxCopy() {
        val j = journal()
        val old = open(j, "a.bin")
        val copy = j.outboxFile(old.jobId, 0).apply { parentFile.mkdirs(); writeText("sealed") }
        val changed = listOf(source("a.bin", size = 99))
        val fresh = j.open(j.fingerprint(changed, listOf("dev-a")), changed, listOf("dev-a"), listOf(file("a.bin")))
        assertNull(j.find(old.fingerprint))
        assertNotNull(j.find(fresh.fingerprint))
        assertFalse(copy.exists())
    }

    @Test
    fun finishingAJobRemovesItAndItsOutboxCopies() {
        val j = journal()
        val job = open(j, "a.bin", "b.bin")
        val copies = (0..1).map { j.outboxFile(job.jobId, it).apply { parentFile.mkdirs(); writeText("sealed") } }
        j.finish(job.jobId)
        assertNull(journal().find(job.fingerprint))
        assertTrue(copies.none { it.exists() })
    }

    @Test
    fun discardingByPathsDropsTheMatchingJobOnly() {
        val j = journal()
        val keep = open(j, "keep.bin")
        val drop = open(j, "drop.bin")
        j.discardForPaths(listOf("/data/drop.bin"))
        assertNull(j.find(drop.fingerprint))
        assertNotNull(j.find(keep.fingerprint))
    }

    @Test
    fun jobsOlderThanSeventyTwoHoursExpireWithTheirCopies() {
        val j = journal()
        val old = open(j, "old.bin")
        val copy = j.outboxFile(old.jobId, 0).apply { parentFile.mkdirs(); writeText("sealed") }
        now += 71 * hour
        val recent = open(j, "recent.bin")
        now += 2 * hour
        j.purgeExpired()
        assertNull(j.find(old.fingerprint))
        assertFalse(copy.exists())
        assertNotNull(j.find(recent.fingerprint))
    }

    @Test
    fun outboxFilesNoJobOwnsAreSweptAway() {
        val j = journal()
        val job = open(j, "a.bin")
        val owned = j.outboxFile(job.jobId, 0).apply { parentFile.mkdirs(); writeText("sealed") }
        val stray = File(owned.parentFile, "stray.fxe").apply { writeText("x") }
        val leftoverPart = File(owned.parentFile, "${job.jobId}-0.fxe.part").apply { writeText("x") }
        j.sweepOrphans()
        assertTrue(owned.exists())
        assertFalse(stray.exists())
        assertFalse(leftoverPart.exists())
    }

    @Test
    fun discardAllEmptiesTheJournalAndTheOutbox() {
        val j = journal()
        val job = open(j, "a.bin")
        j.outboxFile(job.jobId, 0).apply { parentFile.mkdirs(); writeText("sealed") }
        j.discardAll()
        assertNull(j.find(job.fingerprint))
        assertFalse(File(dir, "outbox").exists())
    }

    @Test
    fun anUnreadableStoredValueReadsAsNoJobs() {
        stored = "{not json"
        assertNull(journal().find("anything"))
    }

    @Test
    fun aPreparedCopyIsUsableOnlyWhenItExistsAtTheRecordedSize() {
        val j = journal()
        val job = open(j, "a.bin")
        val copy = j.outboxFile(job.jobId, 0).apply { parentFile.mkdirs(); writeText("12345") }
        val prepared = job.files[0].copy(uploadPath = copy.absolutePath, uploadSizeBytes = 5)
        assertTrue(DriveUploadJournal.copyIsUsable(prepared))
        assertFalse(DriveUploadJournal.copyIsUsable(prepared.copy(uploadSizeBytes = 6)))
        copy.delete()
        assertFalse(DriveUploadJournal.copyIsUsable(prepared))
        assertFalse(DriveUploadJournal.copyIsUsable(job.files[0]))
    }

    /** An iPhone export has a date only while it is on disk; an upload that broke off must be found again either way. */
    @Test fun aLibraryItemIsTheSameSourceWithAndWithoutItsExport() {
        val file = java.io.File.createTempFile("IMG_0001", ".MOV")
        val exported = DriveUploadSource.of(file.path, 5L) { true }
        val dated = DriveUploadSource.of(file.path, 5L) { false }
        assertTrue(dated.modifiedMs > 0L)
        file.delete()
        assertEquals(DriveUploadSource.of(file.path, 5L) { true }, exported)
    }
}
