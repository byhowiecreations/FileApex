package com.fileapex.io

import java.nio.file.Files
import kotlinx.io.EOFException
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import kotlinx.io.writeString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IoLayerTest {
    private fun tempDir(): File = Files.createTempDirectory("fa-io-").toFile().also { it.deleteOnExit() }

    @Test fun fileMembersMatchTheJdk() {
        val dir = tempDir()
        val file = File(dir, "a.tar.gz")
        assertFalse(file.exists())
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(file.exists())
        assertTrue(file.isFile)
        assertFalse(file.isDirectory)
        assertEquals(3L, file.length())
        assertEquals("a.tar.gz", file.name)
        assertEquals("gz", file.extension)
        assertEquals("a.tar", file.nameWithoutExtension)
        assertEquals(dir.path, file.parent)
        assertEquals(dir, file.parentFile)
        assertEquals(File(dir, "b").path, dir.resolve("b").path)
        assertEquals(listOf("a.tar.gz"), dir.list()!!.toList())
        assertEquals(listOf("a.tar.gz"), dir.listFiles()!!.map { it.name })
        assertEquals(emptyList<String>(), dir.listFiles { it.name == "none" }!!.map { it.name })
        assertNull(File(dir, "missing").list())
        assertTrue(file.renameTo(File(dir, "c.bin")))
        assertTrue(File(dir, "c.bin").delete())
        assertFalse(File(dir, "c.bin").delete())
        assertTrue(File(dir, "x/y/z").mkdirs())
    }

    @Test fun sourceAndSinkRoundTripAndAppend() {
        val file = File(tempDir(), "s.bin")
        file.openSink().use { it.writeString("abc") }
        file.openSink(append = true).use { it.writeString("def") }
        assertEquals("abcdef", file.openSource().use { it.readByteArray() }.decodeToString())
        file.openSink().use { it.writeString("z") }
        assertEquals("z", file.openSource().use { it.readByteArray() }.decodeToString())
    }

    @Test fun randomAccessReadsAndWritesAtPositions() {
        val file = File(tempDir(), "r.bin")
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(10)
            raf.seek(4)
            raf.write(byteArrayOf(9, 8, 7))
            raf.sync()
            assertEquals(10L, raf.length())
        }
        RandomAccessFile(file.path, "r").use { raf ->
            raf.seek(4)
            val buf = ByteArray(3)
            raf.readFully(buf, 0, 3)
            assertArrayEquals(byteArrayOf(9, 8, 7), buf)
            raf.seek(9)
            assertEquals(1, raf.read(ByteArray(5)))
            assertThrows(EOFException::class.java) { raf.readFully(ByteArray(4), 0, 4) }
        }
    }

    @Test fun textAndBytesHelpersRoundTrip() {
        val file = File(tempDir(), "t.txt")
        file.writeText("one\ntwo\n")
        file.appendText("three")
        assertEquals("one\ntwo\nthree", file.readText())
        assertEquals(listOf("one", "two", "three"), file.readLines())
        file.writeBytes(byteArrayOf(5, 6))
        assertArrayEquals(byteArrayOf(5, 6), file.readBytes())
        val copy = File(file.parentFile!!, "copy.bin")
        file.copyTo(copy)
        assertArrayEquals(byteArrayOf(5, 6), copy.readBytes())
        assertThrows(IOException::class.java) { file.copyTo(copy) }
        file.writeBytes(byteArrayOf(7))
        file.copyTo(copy, overwrite = true)
        assertArrayEquals(byteArrayOf(7), copy.readBytes())
    }

    @Test fun deleteIfExistsIgnoresMissingFiles() {
        val dir = tempDir()
        val file = File(dir, "gone")
        file.deleteIfExists()
        file.writeBytes(byteArrayOf(1))
        file.deleteIfExists()
        assertFalse(file.exists())
    }

    @Test fun moveReplacesOnlyWhenAsked() {
        val dir = tempDir()
        val from = File(dir, "from").also { it.writeBytes(byteArrayOf(1)) }
        val to = File(dir, "to").also { it.writeBytes(byteArrayOf(2)) }
        assertThrows(IOException::class.java) { moveFile(from, to, replaceExisting = false, atomic = false) }
        assertTrue(from.exists())
        moveFile(from, to, replaceExisting = true, atomic = false)
        assertFalse(from.exists())
        assertArrayEquals(byteArrayOf(1), to.readBytes())
        val again = File(dir, "again").also { it.writeBytes(byteArrayOf(3)) }
        moveFile(again, File(dir, "fresh"), replaceExisting = false, atomic = true)
        assertArrayEquals(byteArrayOf(3), File(dir, "fresh").readBytes())
    }

    @Test fun writableFolderIsReportedAndMissingPathIsNot() {
        val dir = tempDir()
        assertTrue(dir.canWrite())
        assertFalse(File(dir, "missing").canWrite())
    }

    @Test fun confinementFollowsSymbolicLinksAndDotDot() {
        val root = tempDir()
        val outside = tempDir()
        val inner = File(root, "in").also { it.mkdirs() }
        assertTrue(inner.isCanonicallyInside(root))
        assertTrue(root.isCanonicallyInside(root))
        assertFalse(outside.isCanonicallyInside(root))
        assertFalse(File(root, "../" + outside.name).isCanonicallyInside(root))
        val sibling = File(root.parentFile, root.name + "-sibling").also { it.mkdirs(); it.deleteOnExit() }
        assertFalse(sibling.isCanonicallyInside(root))
        val link = File(root, "link")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        assertTrue(link.isSymbolicLink)
        assertFalse(File(link, "x").isCanonicallyInside(root))
        assertFalse(inner.isSymbolicLink)
    }

    @Test fun temporaryFilesLiveInTheTemporaryDirectory() {
        val temp = createTempFile("fa-io-", ".tmp")
        try {
            assertTrue(temp.exists())
            assertEquals(tempDirectory().canonicalPath, temp.parentFile!!.canonicalPath)
            assertTrue(temp.name.startsWith("fa-io-") && temp.name.endsWith(".tmp"))
        } finally {
            temp.delete()
        }
        assertTrue(tempDirectory().isDirectory)
    }

    @Test fun volumeIdentityIsTheSameForFilesOnOneVolume() {
        val dir = tempDir()
        assertEquals(volumeOf(dir), volumeOf(File(dir, "x").also { it.mkdirs() }))
    }

    @Test fun sourceReadFullyFillsTheRequestedChunkInOneCall() {
        val file = File(tempDir(), "chunk.bin")
        val bytes = ByteArray(300_000) { (it % 251).toByte() }
        file.writeBytes(bytes)
        file.openSource().use { source ->
            val buffer = ByteArray(262_144)
            assertEquals(262_144, source.readFully(buffer, 0, buffer.size))
            assertArrayEquals(bytes.copyOf(262_144), buffer)
            assertEquals(300_000 - 262_144, source.readFully(buffer, 0, buffer.size))
            assertEquals(-1, source.readFully(buffer, 0, buffer.size))
        }
    }
}
