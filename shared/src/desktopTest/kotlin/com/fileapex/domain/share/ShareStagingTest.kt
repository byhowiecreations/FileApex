package com.fileapex.domain.share

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** iOS can end a share sheet at any moment, and the copies it was sending then stay behind. */
class ShareStagingTest {
    private val dir: File = Files.createTempDirectory("fileapex-share-staging").toFile()
    private val now = 1_800_000_000_000L

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun folder(name: String, ageHours: Long) = File(dir, name).apply {
        File(this, "0").mkdirs()
        File(this, "0/a.bin").writeText("x")
        setLastModified(now - ageHours * 3_600_000L)
    }

    @Test
    fun onlyOldStagingFoldersAreAbandoned() {
        folder("share-old", 30)
        folder("share-in-use", 1)
        folder("something-else", 30)
        assertEquals(listOf(File(dir, "share-old").path), ShareStaging.abandoned(dir.path, now))
    }
}
