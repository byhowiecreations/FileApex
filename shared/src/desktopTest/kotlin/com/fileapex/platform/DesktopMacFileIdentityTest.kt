package com.fileapex.platform

import com.sun.jna.Native
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The Mac probe on real files: file key from the file system, the tray library finds a moved file by its device and file number. */
class DesktopMacFileIdentityTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    private val probe = MacFileIdentityProbe
    private var earlierNative: FileApexTrayNative? = null

    @Before
    fun loadTheTrayLibrary() {
        val dylib = File("../macos/build/Tray/libFileApexTray.dylib").absoluteFile
        assumeTrue("Mac with the tray library built", DesktopPlatformPaths.isMacOs() && dylib.isFile)
        earlierNative = DesktopMacTrayBridge.native
        // Loaded directly: the bridge's own load also hands the TLS identity to the native client, which a test must not touch.
        DesktopMacTrayBridge.native = Native.load(dylib.absolutePath, FileApexTrayNative::class.java)
    }

    @After
    fun restore() {
        if (DesktopPlatformPaths.isMacOs()) DesktopMacTrayBridge.native = earlierNative
    }

    private fun capture(file: File): DesktopFileIdentity {
        val identity = DesktopFileLocator.capture(file.path, probe)
        assertNotNull("a file on disk has an identity", identity)
        return identity!!
    }

    private fun assertMovedTo(expected: File, where: DesktopFileWhereabouts) {
        assertTrue("expected a move, got $where", where is DesktopFileWhereabouts.Moved)
        val moved = where as DesktopFileWhereabouts.Moved
        assertEquals(expected.canonicalPath, File(moved.path).canonicalPath)
        assertEquals("the same file", where.identity?.key, DesktopFileLocator.capture(expected.path, probe)?.key)
    }

    @Test
    fun anUntouchedFileIsTheSame() {
        val file = tempDir.newFile("report.pdf")
        assertEquals(DesktopFileWhereabouts.Same, DesktopFileLocator.locate(file.path, capture(file), probe))
    }

    @Test
    fun aFileRenamedInPlaceIsFollowed() {
        val file = tempDir.newFile("screenshot.png")
        val identity = capture(file)
        val renamed = File(tempDir.root, "screenshot renamed.png")
        assertTrue(file.renameTo(renamed))
        assertMovedTo(renamed, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aFileMovedToAnotherFolderWithANewNameIsFoundByItsFileNumber() {
        val file = tempDir.newFile("invoice.pdf")
        file.writeText("pdf")
        val identity = capture(file)
        val moved = File(tempDir.newFolder("Archive", "2026"), "invoice paid.pdf")
        assertTrue(file.renameTo(moved))
        assertEquals(moved.canonicalPath, File(probe.find(identity)!!).canonicalPath)
        assertMovedTo(moved, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aFolderMovedAndRenamedIsFollowed() {
        val folder = tempDir.newFolder("Photos")
        File(folder, "one.png").writeText("1")
        val identity = capture(folder)
        val moved = File(tempDir.newFolder("Old"), "Photos 2026")
        assertTrue(folder.renameTo(moved))
        assertMovedTo(moved, DesktopFileLocator.locate(folder.path, identity, probe))
    }

    @Test
    fun aNameWithEmojiAndAccentsIsFollowed() {
        val file = tempDir.newFile("photo 📸 Māori.png")
        val identity = capture(file)
        val moved = File(tempDir.newFolder("Sorted"), "新しい 📸.png")
        assertTrue(file.renameTo(moved))
        assertMovedTo(moved, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aMovedFileIsFollowedEvenWhenANewFileTookItsOldName() {
        val file = tempDir.newFile("notes.pdf")
        file.writeText("original")
        val identity = capture(file)
        val moved = File(tempDir.newFolder("Done"), "notes.pdf")
        assertTrue(file.renameTo(moved))
        file.writeText("a different file with the old name")
        assertMovedTo(moved, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aDifferentFileAtTheOldPathIsNeverTaken() {
        val file = tempDir.newFile("notes.pdf")
        file.writeText("original")
        val identity = capture(file)
        assertTrue(file.delete())
        file.writeText("a different file with the same name")
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aDeletedFileIsGone() {
        val file = tempDir.newFile("gone.png")
        val identity = capture(file)
        assertTrue(file.delete())
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aFileMovedIntoATrashFolderCountsAsGone() {
        val file = tempDir.newFile("old.png")
        val identity = capture(file)
        val trashed = File(tempDir.newFolder(".Trash"), "old.png")
        assertTrue(file.renameTo(trashed))
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }
}
