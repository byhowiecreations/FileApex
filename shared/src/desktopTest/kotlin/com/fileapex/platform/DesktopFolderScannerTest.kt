package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopFolderScannerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val root by lazy { tmp.newFolder("root").canonicalFile }
    private fun make(path: String, size: Int) = File(root, path).apply { parentFile.mkdirs(); writeBytes(ByteArray(size)) }
    private fun scanner(home: File = File("/nobody"), most: Int = 1000) = DesktopFolderScanner(home, mac = true, smallestListed = 100, mostListed = most)
    private fun scan(scanner: DesktopFolderScanner = scanner(), at: File = root) = runBlocking(Dispatchers.IO) { scanner.scan(at.path) {} }
    private fun path(name: String) = File(root, name).path.replace('\\', '/')

    @Test fun largeFilesAreListedAndSmallOnesCountInTheirFolders() {
        make("a/big.jpg", 500)
        make("a/b/mid.pdf", 200)
        make("a/b/small.txt", 10)
        val scan = scan()
        assertEquals(listOf("big.jpg", "mid.pdf"), scan.largest.map { it.name })
        assertEquals(listOf("big.jpg"), scan.byCategory.getValue(StorageCategory.Images).map { it.name })
        assertEquals(710L, scan.folders!!.getValue(path("a")).bytes)
        assertEquals(210L, scan.folders!!.getValue(path("a/b")).bytes)
        assertEquals(2, scan.folders!!.getValue(path("a/b")).fileCount)
        assertEquals(listOf(path("a")), childFolders(scan.folders!!, path("").trimEnd('/')).map { it.path })
        assertTrue(scan.usage.totalBytes > 0)
    }

    @Test fun hiddenFoldersLinksAndTheLibraryAreLeftAlone() {
        make(".cache/x.bin", 500)
        make("Library/app.db", 500)
        make("real/x.bin", 500)
        Files.createSymbolicLink(File(root, "link").toPath(), File(root, "real").toPath())
        assertEquals(listOf(path("real/x.bin")), scan(scanner(home = root)).everything.map { it.path })
        assertEquals("only the one in the home folder", 2, scan().everything.size)
    }

    @Test fun anotherDriveMountedInsideTheFolderIsLeftOut() {
        make("a/x.bin", 500)
        make("nas/huge.bin", 500)
        val scan = scan(DesktopFolderScanner(File("/nobody"), mac = false, smallestListed = 100, sameDrive = { _, child -> child.fileName.toString() != "nas" }))
        assertEquals(listOf("x.bin"), scan.everything.map { it.name })
        assertEquals("the real check keeps ordinary folders", 2, scan(DesktopFolderScanner(File("/nobody"), mac = false, smallestListed = 100)).everything.size)
    }

    @Test fun volumesOfOneMacDiskAreOneDrive() {
        assertEquals(driveFamily("/dev/disk3s1s1"), driveFamily("/dev/disk3s5"))
        assertTrue(driveFamily("/dev/disk3s5") != driveFamily("/dev/disk4s1"))
        assertTrue(driveFamily("/dev/sda2") != driveFamily("/dev/sda3"))
        assertEquals("nas:/share", driveFamily("nas:/share"))
    }

    @Test fun aMacPackageIsOneItemSoNothingInsideItIsOffered() {
        make("Photos Library.photoslibrary/originals/1.jpg", 300)
        make("Photos Library.photoslibrary/originals/2.jpg", 300)
        val scan = scan()
        assertEquals(listOf("Photos Library.photoslibrary" to 600L), scan.everything.map { it.name to it.sizeBytes })
        assertTrue(findDuplicateGroups(scan.everything, minBytes = 1).isEmpty())
    }

    @Test fun aFolderThatCannotBeReadIsCounted() {
        val locked = make("locked/x.bin", 500).parentFile
        locked.setReadable(false)
        try {
            assumeFalse(locked.list() != null)
            make("open.bin", 500)
            val scan = scan()
            assertEquals(1, scan.unreadableFolders)
            assertEquals(listOf("open.bin"), scan.everything.map { it.name })
        } finally {
            locked.setReadable(true)
        }
    }

    @Test fun theListStaysBoundedWhileFolderSizesStayWhole() {
        repeat(5) { make("f/$it.bin", 100 + it) }
        val scan = scan(scanner(most = 3))
        assertEquals(3, scan.everything.size)
        assertEquals(510L, scan.folders!!.getValue(path("f")).bytes)
        assertEquals("the largest are kept", listOf(104L, 103L, 102L), scan.largest.map { it.sizeBytes })
    }

    @Test fun cancellingStopsTheWalk() = runBlocking {
        repeat(50) { make("d$it/x.bin", 200) }
        var seen = 0
        val job = async(Dispatchers.IO) { scanner().scan(root.path) { seen = it; if (it >= 5) cancel() } }
        val failure = runCatching { job.await() }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertTrue("stopped after $seen", seen < 50)
    }

    @Test fun trashedFilesLeaveTheScanWithoutReadingAgain() {
        make("a/big.jpg", 500)
        make("a/mid.pdf", 200)
        val left = scan().without(setOf(path("a/big.jpg")))
        assertEquals(listOf("mid.pdf"), left.everything.map { it.name })
        assertTrue(left.byCategory.getValue(StorageCategory.Images).isEmpty())
        assertEquals(200L, left.folders!!.getValue(path("a")).bytes)
        assertEquals(1, left.folders!!.getValue(path("a")).fileCount)
    }
}
