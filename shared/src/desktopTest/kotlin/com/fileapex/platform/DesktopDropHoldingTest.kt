package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Holding copies of promised files (Photos, Mail) live in one app folder, and only they are ever deleted. */
class DesktopDropHoldingTest {
    @get:Rule
    val tempDir = TemporaryFolder()

    private fun holding() = DesktopDropHolding(File(tempDir.root, "holding"))

    @Test
    fun itOwnsOnlyPathsInsideItsFolder() {
        val holding = holding()
        val root = holding.root
        assertTrue(holding.owns(File(root, "drop-1/photo.jpg").path))
        assertFalse("the folder itself", holding.owns(root.path))
        assertFalse(holding.owns(File(tempDir.root, "photo.jpg").path))
        assertFalse("a look-alike sibling folder", holding.owns(File(tempDir.root, "holding-old/photo.jpg").path))
        assertFalse("climbing out", holding.owns(File(root, "drop-1/../../photo.jpg").path))
    }

    @Test
    fun releasingACopyDeletesItAndItsEmptyDropFolderButNotItsNeighbours() {
        val holding = holding()
        val drop = File(holding.root, "drop-1").apply { mkdirs() }
        val photo = File(drop, "photo.jpg").apply { writeText("a") }
        val other = File(drop, "other.jpg").apply { writeText("b") }

        holding.release(photo.path)
        assertFalse(photo.exists())
        assertTrue("another item of the same drop stays", other.exists())

        holding.release(other.path)
        assertFalse("an emptied drop folder goes too", drop.exists())
        assertTrue(holding.root.isDirectory)
    }

    @Test
    fun aReleasedFolderGoesWithEverythingInIt() {
        val holding = holding()
        val album = File(holding.root, "drop-2/Album").apply { mkdirs() }
        File(album, "one.jpg").writeText("1")
        File(album, "sub").mkdirs()
        File(album, "sub/two.jpg").writeText("2")
        holding.release(album.path)
        assertFalse(File(holding.root, "drop-2").exists())
    }

    @Test
    fun aFileOutsideTheFolderIsNeverDeleted() {
        val holding = holding()
        val original = tempDir.newFile("original.jpg").apply { writeText("keep") }
        holding.release(original.path)
        holding.release(File(holding.root, "../original.jpg").path)
        assertTrue(original.exists())
    }

    @Test
    fun aLinkInsideTheFolderIsRemovedWithoutTouchingWhatItPointsTo() {
        assumeTrue("symbolic links", !DesktopPlatformPaths.isWindows())
        val holding = holding()
        val target = tempDir.newFolder("user-folder")
        File(target, "precious.txt").writeText("keep")
        val drop = File(holding.root, "drop-3").apply { mkdirs() }
        val link = File(drop, "link")
        Files.createSymbolicLink(link.toPath(), target.toPath())

        holding.release(drop.path)
        assertFalse(drop.exists())
        assertEquals("keep", File(target, "precious.txt").readText())
    }

    @Test
    fun clearingEmptiesTheFolderLeftFromAnEarlierRun() {
        val holding = holding()
        File(holding.root, "drop-4").mkdirs()
        File(holding.root, "drop-4/left.jpg").writeText("x")
        holding.open().forEach(holding::release)
        assertTrue(holding.root.isDirectory)
        assertEquals(0, holding.root.listFiles()?.size)
    }

    @Test
    fun theHoldingFolderIsPrivateToTheApp() {
        assumeTrue(!DesktopPlatformPaths.isWindows())
        val holding = holding()
        holding.open()
        val mode = Files.getPosixFilePermissions(holding.root.toPath())
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"), mode)
    }
}
