package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.rules.TemporaryFolder

/** The Windows probe on real NTFS files: volume serial plus file index, reopened by OpenFileById after a move. */
class DesktopWindowsFileIdentityTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    private val probe = WindowsFileIdentityProbe

    @Before
    fun onlyOnWindows() {
        assumeTrue("the Windows probe needs kernel32", DesktopPlatformPaths.isWindows())
    }

    private fun capture(file: File): DesktopFileIdentity {
        val identity = DesktopFileLocator.capture(file.path, probe)
        assertNotNull("a file on disk has an identity", identity)
        return identity!!
    }

    private fun assertMovedTo(expected: File, where: DesktopFileWhereabouts) {
        assertTrue("expected a move, got $where", where is DesktopFileWhereabouts.Moved)
        val moved = where as DesktopFileWhereabouts.Moved
        assertTrue("${moved.path} is $expected", Files.isSameFile(expected.toPath(), File(moved.path).toPath()))
        assertEquals(expected.canonicalPath, File(moved.path).canonicalPath)
        assertNotNull("the new place has an identity too", moved.identity)
    }

    @Test
    fun aFileKeepsItsKeyAndTwoFilesHaveDifferentKeys() {
        val a = tempDir.newFile("a.txt")
        val b = tempDir.newFile("b.txt")
        val key = probe.keyOf(a.path)
        assertNotNull(key)
        assertEquals(key, probe.keyOf(a.path))
        assertNotEquals(key, probe.keyOf(b.path))
        assertEquals(DesktopFileWhereabouts.Same, DesktopFileLocator.locate(a.path, capture(a)))
    }

    @Test
    fun theHintIsTheDriveTheFileIsOn() {
        val file = tempDir.newFile("a.txt")
        assertEquals(file.toPath().root.toString(), capture(file).hint)
    }

    @Test
    fun aFileMovedToAnotherFolderIsFoundByItsFileId() {
        val file = tempDir.newFile("report.pdf")
        file.writeText("report")
        val identity = capture(file)
        val moved = File(tempDir.newFolder("elsewhere", "deeper"), "renamed report.pdf")
        assertTrue(file.renameTo(moved))
        assertEquals(moved.canonicalPath, File(probe.find(identity)!!).canonicalPath)
        assertMovedTo(moved, DesktopFileLocator.locate(file.path, identity))
    }

    @Test
    fun aFolderMovedAndRenamedIsFound() {
        val folder = tempDir.newFolder("photos")
        File(folder, "one.jpg").writeText("1")
        val identity = capture(folder)
        val moved = File(tempDir.newFolder("archive"), "photos 2026")
        assertTrue(folder.renameTo(moved))
        assertMovedTo(moved, DesktopFileLocator.locate(folder.path, identity))
    }

    @Test
    fun aNameOutsideTheCodePageIsFollowed() {
        val file = tempDir.newFile("photo 📸 Māori.txt")
        val identity = capture(file)
        val moved = File(tempDir.root, "新しい 📸.txt")
        assertTrue(file.renameTo(moved))
        assertMovedTo(moved, DesktopFileLocator.locate(file.path, identity))
    }

    @Test
    fun aDifferentFileAtTheOldPathIsNeverTaken() {
        val file = tempDir.newFile("notes.txt")
        file.writeText("first")
        val identity = capture(file)
        assertTrue(file.delete())
        file.writeText("a different file with the same name")
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity))
    }

    @Test
    fun aDeletedFileIsGone() {
        val file = tempDir.newFile("gone.txt")
        val identity = capture(file)
        assertTrue(file.delete())
        assertEquals(null, probe.find(identity))
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity))
    }

    @Test
    fun aFileMovedIntoTheRecycleBinCountsAsGone() {
        val file = tempDir.newFile("photo.jpg")
        val identity = capture(file)
        val bin = File(tempDir.newFolder("\$Recycle.Bin", "S-1-5-21"), "\$R1A2B3C.jpg")
        assertTrue(file.renameTo(bin))
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity))
    }

    @Test
    fun aMissingFileHasNoIdentity() {
        assertEquals(null, DesktopFileLocator.capture(File(tempDir.root, "missing.txt").path, probe))
    }
}
