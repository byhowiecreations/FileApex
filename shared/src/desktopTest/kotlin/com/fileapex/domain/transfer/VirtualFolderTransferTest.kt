package com.fileapex.domain.transfer

import com.fileapex.domain.model.RemoteFileItem
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sending an album: its pictures exist only as a listing, so the tree is built from that listing, not from the disk. */
class VirtualFolderTransferTest {
    private fun file(dir: String, name: String, size: Long) =
        RemoteFileItem(name, "$dir/$name", size, 0L, false, "image/jpeg")

    @Test fun anAlbumExpandsToItsListedPictures() {
        val album = createTempDirectory("album").toFile().also { it.deleteOnExit() }
        val listed = mapOf(album.path to (emptyList<RemoteFileItem>() to listOf(file(album.path, "a.jpg", 10), file(album.path, "b.mov", 20))))
        val out = LocalTransferTree.expandAbsolutePaths(listOf(album.path)) { listed[it] }
        assertEquals(listOf(album.name, "a.jpg", "b.mov"), out.map { it.fileName })
        assertEquals(listOf("${album.name}", "${album.name}/a.jpg", "${album.name}/b.mov"), out.map { it.relativeDestPath })
        assertEquals(listOf(0L, 10L, 20L), out.map { it.sizeBytes })
        assertEquals(listOf(true, false, false), out.map { it.isDirectory })
    }

    @Test fun aFolderTheDriveDoesNotKnowIsWalkedOnDisk() {
        val dir = createTempDirectory("real").toFile().also { it.deleteOnExit() }
        java.io.File(dir, "x.txt").also { it.writeText("hi"); it.deleteOnExit() }
        val out = LocalTransferTree.expandAbsolutePaths(listOf(dir.path)) { null }
        assertEquals(listOf(dir.name, "x.txt"), out.map { it.fileName })
    }
}
