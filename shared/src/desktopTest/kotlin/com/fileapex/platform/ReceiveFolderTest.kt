package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReceiveFolderTest {
    private lateinit var base: File

    @Before
    fun setUp() {
        base = Files.createTempDirectory("fileapex-receive").toFile()
    }

    @After
    fun tearDown() {
        base.deleteRecursively()
    }

    @Test
    fun anExistingWritableFolderIsUsable() {
        assertTrue(ReceiveFolder.usable(base.absolutePath))
    }

    @Test
    fun blankRelativeMissingAndFilePathsAreNotUsable() {
        val file = File(base, "a.txt").also { it.writeText("x") }
        assertFalse(ReceiveFolder.usable(""))
        assertFalse(ReceiveFolder.usable("   "))
        assertFalse(ReceiveFolder.usable("relative/folder"))
        assertFalse(ReceiveFolder.usable(File(base, "missing").absolutePath))
        assertFalse(ReceiveFolder.usable(file.absolutePath))
    }

    @Test
    fun aFolderWithParentSegmentsIsNotUsable() {
        assertFalse(ReceiveFolder.usable(base.absolutePath + "/../" + base.name))
    }

    @Test
    fun aUsableChoiceGetsTheFileApexSubfolder() {
        assertEquals(File(base, "FileApex"), ReceiveFolder.baseOrNull(base.absolutePath)?.let { File(it, DownloadsPaths.FOLDER_NAME) })
    }

    @Test
    fun anUnusableChoiceFallsBackToTheDefaultBase() {
        assertNull(ReceiveFolder.baseOrNull(File(base, "gone").absolutePath))
        val fallback = File(base, "default")
        assertEquals(File(fallback, "FileApex"), ReceiveFolder.resolve(File(base, "gone").absolutePath, fallback))
    }

    @Test
    fun aChoiceOnAnUnpluggedDriveFallsBackAndComesBackWhenItReturns() {
        val drive = File(base, "drive")
        val fallback = File(base, "default")
        assertEquals(File(fallback, "FileApex"), ReceiveFolder.resolve(drive.absolutePath, fallback))
        drive.mkdirs()
        assertEquals(File(drive, "FileApex"), ReceiveFolder.resolve(drive.absolutePath, fallback))
    }

    @Test
    fun withTheSubfolderOffTheChosenFolderItselfReceivesTheFiles() {
        val chosen = File(base, "chosen").also { it.mkdirs() }
        val fallback = File(base, "default")
        assertEquals(chosen, ReceiveFolder.resolve(chosen.absolutePath, fallback, inSubfolder = false))
        assertTrue(chosen.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun withTheSubfolderOffAMissingChoiceStillFallsBackToTheFileApexFolder() {
        val fallback = File(base, "default")
        assertEquals(File(fallback, "FileApex"), ReceiveFolder.resolve(File(base, "gone").absolutePath, fallback, inSubfolder = false))
    }

    @Test
    fun theLabelAbbreviatesTheHomeFolderOnMacAndLinuxOnly() {
        assertEquals("~/Downloads/FileApex", ReceiveFolder.displayLabel("/Users/cliff/Downloads/FileApex", "/Users/cliff", windows = false))
        assertEquals("/Volumes/ADATA/FileApex", ReceiveFolder.displayLabel("/Volumes/ADATA/FileApex", "/Users/cliff", windows = false))
        assertEquals("/Users/cliffy/x", ReceiveFolder.displayLabel("/Users/cliffy/x", "/Users/cliff", windows = false))
        assertEquals("C:\\Users\\cliff\\Downloads\\FileApex", ReceiveFolder.displayLabel("C:\\Users\\cliff\\Downloads\\FileApex", "C:\\Users\\cliff", windows = true))
    }
}
