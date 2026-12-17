package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A staged item follows its file through renames and moves, and never takes a different file put at its old path. */
class DesktopFileIdentityTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    /** The Mac and Linux rules on real files, with [found] standing in for the platform search (the Mac lookup by file number). */
    private class FileKeyProbe(var found: String? = null) : DesktopFileIdentityProbe {
        override fun keyOf(path: String): String? = UnixFileIdentityProbe.keyOf(path)
        override fun hintFor(path: String): String? = "hint:$path"
        override fun find(identity: DesktopFileIdentity): String? = found
    }

    private fun capture(file: File, probe: DesktopFileIdentityProbe): DesktopFileIdentity {
        val identity = DesktopFileLocator.capture(file.path, probe)
        assertNotNull("a file on disk has an identity", identity)
        return identity!!
    }

    @Test
    fun anUntouchedFileIsWhereItWas() {
        assumeTrue("file keys exist on Mac and Linux", !DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("a.txt")
        val identity = capture(file, probe)
        assertEquals("hint:${file.path}", identity.hint)
        assertEquals(DesktopFileWhereabouts.Same, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aFileRenamedInItsFolderIsFoundWithoutAnyPlatformSearch() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("draft.txt")
        val identity = capture(file, probe)
        val renamed = File(file.parentFile, "final.txt")
        assertTrue(file.renameTo(renamed))
        val where = DesktopFileLocator.locate(file.path, identity, probe)
        assertEquals(renamed.path, (where as DesktopFileWhereabouts.Moved).path)
    }

    @Test
    fun aFolderRenamedInPlaceIsFollowedToo() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val folder = tempDir.newFolder("photos")
        val identity = capture(folder, probe)
        val renamed = File(folder.parentFile, "holiday photos")
        assertTrue(folder.renameTo(renamed))
        assertEquals(renamed.path, (DesktopFileLocator.locate(folder.path, identity, probe) as DesktopFileWhereabouts.Moved).path)
    }

    @Test
    fun aFileMovedToAnotherFolderIsFoundOnlyThroughThePlatformSearch() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("report.pdf")
        val identity = capture(file, probe)
        val moved = File(tempDir.newFolder("archive"), "report.pdf")
        assertTrue(file.renameTo(moved))

        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
        probe.found = moved.path
        assertEquals(moved.path, (DesktopFileLocator.locate(file.path, identity, probe) as DesktopFileWhereabouts.Moved).path)
    }

    @Test
    fun aDifferentFilePutAtTheOldPathIsNeverTaken() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("notes.txt")
        val identity = capture(file, probe)
        // The original stays on disk elsewhere, so the new file cannot reuse its inode.
        assertTrue(file.renameTo(File(tempDir.newFolder("away"), "notes.txt")))
        file.writeText("someone else's file")

        probe.found = file.path
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aDeletedFileIsGone() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("gone.txt")
        val identity = capture(file, probe)
        assertTrue(file.delete())
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun aFileFoundInTheTrashCountsAsGone() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val probe = FileKeyProbe()
        val file = tempDir.newFile("photo.jpg")
        val identity = capture(file, probe)
        val trashed = File(tempDir.newFolder(".Trash"), "photo.jpg")
        assertTrue(file.renameTo(trashed))
        probe.found = trashed.path
        assertEquals(DesktopFileWhereabouts.Gone, DesktopFileLocator.locate(file.path, identity, probe))
    }

    @Test
    fun trashAndRecycleBinFoldersAreKnownOnEveryDesktop() {
        listOf(
            "/Users/ann/.Trash/a.txt",
            "/Volumes/USB/.Trashes/501/a.txt",
            "/home/ann/.local/share/Trash/files/a.txt",
            "/media/ann/usb/.Trash-1000/files/a.txt",
            "C:\\\$Recycle.Bin\\S-1-5-21\\\$R1.txt",
            "D:\\\$RECYCLE.BIN\\S-1-5-21\\\$R2.txt"
        ).forEach { assertTrue(it, DesktopFileLocator.isInTrash(it)) }
        listOf(
            "/Users/ann/Documents/Trash notes.txt",
            "/home/ann/Trash/a.txt",
            "C:\\Users\\ann\\Recycle Bin ideas.txt"
        ).forEach { assertFalse(it, DesktopFileLocator.isInTrash(it)) }
    }

    @Test
    fun aFileThatCannotBeIdentifiedHasNoIdentity() {
        assertEquals(null, DesktopFileLocator.capture(File(tempDir.root, "missing.txt").path, FileKeyProbe()))
    }
}
