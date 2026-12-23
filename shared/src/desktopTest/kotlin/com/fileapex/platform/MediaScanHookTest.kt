package com.fileapex.platform

import com.fileapex.network.SocketFileStreamer
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaScanHookTest {
    private lateinit var tempDir: File
    private val scanned = mutableListOf<String>()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("fileapex-mediascan-test").toFile()
        scanned.clear()
        MediaScanHooks.testListener = { scanned.add(it) }
    }

    @After
    fun tearDown() {
        MediaScanHooks.testListener = null
        tempDir.deleteRecursively()
    }

    @Test
    fun finalizePartNotifiesMediaScanner() {
        val part = File(tempDir, "photo.jpg.part").apply { writeText("img") }
        val target = File(tempDir, "photo.jpg").absolutePath
        val landed = SocketFileStreamer.finalizePart(part.absolutePath, target)
        assertEquals(listOf(landed), scanned)
    }

    @Test
    fun copyLocalEntryNotifiesMediaScanner() {
        val src = File(tempDir, "pic.png").apply { writeText("png") }
        val destDir = File(tempDir, "out").apply { mkdirs() }
        copyLocalEntryInto(src.absolutePath, destDir.absolutePath)
        assertEquals(listOf(File(destDir, "pic.png").absolutePath), scanned)
    }

    @Test
    fun moveLocalEntryNotifiesMediaScanner() {
        val src = File(tempDir, "clip.mp4").apply { writeText("vid") }
        val destDir = File(tempDir, "moved").apply { mkdirs() }
        moveLocalEntryInto(src.absolutePath, destDir.absolutePath, "clip.mp4")
        assertTrue(File(destDir, "clip.mp4").absolutePath in scanned)
    }

    @Test
    fun renameLocalEntryNotifiesMediaScanner() {
        val src = File(tempDir, "old.jpg").apply { writeText("jpg") }
        val renamed = renameLocalEntry(src.absolutePath, "new.jpg")
        assertEquals(listOf(renamed), scanned)
    }
}
