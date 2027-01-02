package com.fileapex.platform

import com.fileapex.friends.transfer.FriendsWire
import com.fileapex.network.InboxTarget
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorableEntryNameTest {

    @Test
    fun replacesEveryWindowsForbiddenCharacterAndKeepsExtension() {
        assertEquals("Meeting 10_30.pdf", storableEntryName("Meeting 10:30.pdf", windowsRules = true))
        assertEquals("What_.txt", storableEntryName("What?.txt", windowsRules = true))
        assertEquals("a_b_c_d_e_f_g_h.txt", storableEntryName("a<b>c:d\"e|f?g*h.txt", windowsRules = true))
        assertEquals("ctrl_a_b.log", storableEntryName("ctrl\u0001a\u001Fb.log", windowsRules = true))
    }

    @Test
    fun prefixesWindowsReservedDeviceNamesAndKeepsExtension() {
        assertEquals("file_CON.txt", storableEntryName("CON.txt", windowsRules = true))
        assertEquals("file_nul", storableEntryName("nul", windowsRules = true))
        assertEquals("file_PRN.tar.gz", storableEntryName("PRN.tar.gz", windowsRules = true))
        assertEquals("file_COM1.log", storableEntryName("COM1.log", windowsRules = true))
        assertEquals("file_lpt9", storableEntryName("lpt9", windowsRules = true))
        assertEquals("file_AUX .txt", storableEntryName("AUX .txt", windowsRules = true))
    }

    @Test
    fun trimsTrailingDotsAndSpacesOnWindows() {
        assertEquals("report.txt", storableEntryName("report.txt ", windowsRules = true))
        assertEquals("report.txt", storableEntryName("report.txt.", windowsRules = true))
        assertEquals("trailing", storableEntryName("trailing...", windowsRules = true))
        assertEquals("file", storableEntryName("...", windowsRules = true))
        assertEquals("file", storableEntryName("   ", windowsRules = true))
    }

    @Test
    fun truncatesVeryLongNamesWhileKeepingExtension() {
        val longName = "a".repeat(300) + ".pdf"
        val cleaned = storableEntryName(longName, windowsRules = true)
        assertTrue("Expected <= 160 chars, got ${cleaned.length}", cleaned.length <= 160)
        assertTrue("Expected .pdf extension, got $cleaned", cleaned.endsWith(".pdf"))

        val longCjk = "文".repeat(120) + ".pdf"
        val cleanedCjk = storableEntryName(longCjk, windowsRules = false)
        assertTrue("Expected <= 200 UTF-8 bytes, got ${cleanedCjk.encodeToByteArray().size}", cleanedCjk.encodeToByteArray().size <= 200)
        assertTrue("Expected .pdf extension, got $cleanedCjk", cleanedCjk.endsWith(".pdf"))
    }

    @Test
    fun leavesNamesTheHostCanStoreUnchanged() {
        assertEquals("Meeting 10:30.pdf", storableEntryName("Meeting 10:30.pdf", windowsRules = false))
        assertEquals("What?.txt", storableEntryName("What?.txt", windowsRules = false))
        assertEquals("CON.txt", storableEntryName("CON.txt", windowsRules = false))
        assertEquals("trailing.", storableEntryName("trailing.", windowsRules = false))
        assertEquals("trailing ", storableEntryName("trailing ", windowsRules = false))

        assertEquals("Meeting 10_30.pdf", storableEntryName("Meeting 10_30.pdf", windowsRules = true))
        assertEquals("photo (1).jpg", storableEntryName("photo (1).jpg", windowsRules = true))
        assertEquals("file .txt", storableEntryName("file .txt", windowsRules = true))
        assertEquals("café.pdf", storableEntryName("café.pdf", windowsRules = true))
    }

    @Test
    fun cleansNestedFolderSegmentsOnWindowsOnly() {
        assertEquals("Meeting 10_30/What_.txt", storableRelativePath("Meeting 10:30/What?.txt", windowsRules = true))
        assertEquals("file_CON/report.txt", storableRelativePath("CON/report.txt ", windowsRules = true))
        assertEquals("Meeting 10:30/What?.txt", storableRelativePath("Meeting 10:30/What?.txt", windowsRules = false))
    }

    @Test
    fun inboxTargetCleansWindowsPathsAndLeavesUnixPathsAlone() {
        val winInbox = "C:\\Users\\cliff\\Downloads\\FileApex"
        assertEquals("$winInbox/Meeting 10_30.pdf", InboxTarget.resolve("@inbox/Meeting 10:30.pdf", winInbox))
        assertEquals("$winInbox/Dir_1/file_CON.txt", InboxTarget.resolve("@inbox/Dir:1/CON.txt", winInbox))
        assertEquals("C:/Users/cliff/Docs/What_.txt", InboxTarget.resolve("C:/Users/cliff/Docs/What?.txt", winInbox))

        val macInbox = "/Users/cliff/Downloads/FileApex"
        assertEquals("$macInbox/Meeting 10:30.pdf", InboxTarget.resolve("@inbox/Meeting 10:30.pdf", macInbox))
    }

    @Test
    fun uniqueFileNamesSeparatesCaseOnlyCollisionsWhenCaseInsensitive() {
        val dir = Files.createTempDirectory("unique-case-test").toFile()
        try {
            val first = UniqueFileNames.resolveInDirectory(dir.absolutePath, "IMG_1.JPG", emptySet(), caseInsensitive = true)
            val second = UniqueFileNames.resolveInDirectory(dir.absolutePath, "img_1.jpg", setOf(first), caseInsensitive = true)
            assertEquals("IMG_1.JPG", File(first).name)
            assertEquals("img_1 (1).jpg", File(second).name)

            val linuxSecond = UniqueFileNames.resolveInDirectory(dir.absolutePath, "img_1.jpg", setOf(first), caseInsensitive = false)
            assertEquals("img_1.jpg", File(linuxSecond).name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun friendsWireSafeNameUsesUnderscoreReplacementAndKeepsExtension() {
        assertEquals("Meeting 10_30.pdf", FriendsWire.safeName("Meeting 10:30.pdf"))
        assertEquals("What_.txt", FriendsWire.safeName("What?.txt"))
        assertEquals("file_CON.txt", FriendsWire.safeName("CON.txt"))
        assertNotEquals(".fileapex-00000000000000000000000000000000.part", FriendsWire.safeName(".fileapex-00000000000000000000000000000000.part"))
    }

    @Test
    fun zipExtractionHandlesCaseCollisionsAndWindowsForbiddenNames() {
        val root = Files.createTempDirectory("unzip-safety-test").toFile()
        try {
            val archive = File(root, "mixed.zip")
            ZipOutputStream(archive.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("IMG_1.JPG"))
                zip.write("UPPER".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("img_1.jpg"))
                zip.write("lower".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("dir:1/Meeting 10:30.pdf"))
                zip.write("pdf-bytes".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("CON.txt"))
                zip.write("con-bytes".toByteArray())
                zip.closeEntry()
            }
            val out = File(extractZipSafely(archive, ZipExtractLimits(), Long.MAX_VALUE, windowsRules = true))
            val files = out.walkTopDown().filter { it.isFile }.toList()
            val contents = files.map { it.readText() }.toSet()
            assertEquals(setOf("UPPER", "lower", "pdf-bytes", "con-bytes"), contents)
            assertTrue(File(out, "dir_1/Meeting 10_30.pdf").isFile)
            assertTrue(File(out, "file_CON.txt").isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
