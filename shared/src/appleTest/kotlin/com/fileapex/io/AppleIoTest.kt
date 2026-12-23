package com.fileapex.io

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.io.EOFException
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import kotlinx.io.writeString
import platform.posix.symlink

class AppleIoTest {
    private fun tempDir(): File = File(tempDirectory(), "fa-io-" + com.fileapex.security.crypto.secureRandomBytes(4).toHexString()).also { it.mkdirs() }

    @Test fun fileMembersFollowJavaIoFile() {
        val dir = tempDir()
        val file = File(dir, "a.tar.gz")
        assertFalse(file.exists())
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(file.exists()); assertTrue(file.isFile); assertFalse(file.isDirectory)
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
        assertTrue(File(dir, "x/y/z").isDirectory)
    }

    @Test fun pathsNormaliseLikeJava() {
        assertEquals("/a/b", File("/a//b/").path)
        assertEquals("/", File("/").path)
        assertNull(File("/").parent)
        assertEquals("/", File("/a").parent)
        assertNull(File("a").parent)
        assertEquals("a", File("a/b").parent)
        assertEquals("/x/y", File("/x", "y").path)
        assertEquals("/abs", File("/x").resolve("/abs").path)
        assertTrue(File("/a").isAbsolute); assertFalse(File("a").isAbsolute)
        assertTrue(File("rel").absolutePath.startsWith("/"))
        assertTrue(File("/p/.hidden").isHidden)
        assertNotEquals(File("/a"), File("/b"))
    }

    @Test fun sourceAndSinkRoundTripAndAppend() {
        val file = File(tempDir(), "s.bin")
        file.openSink().use { it.writeString("abc") }
        file.openSink(append = true).use { it.writeString("def") }
        assertEquals("abcdef", file.openSource().use { it.readByteArray() }.decodeToString())
        file.openSink().use { it.writeString("z") }
        assertEquals("z", file.readText())
    }

    @Test fun randomAccessReadsAndWritesAtPositions() {
        val file = File(tempDir(), "r.bin")
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(10)
            raf.seek(4)
            raf.write(byteArrayOf(9, 8, 7))
            raf.sync()
            assertEquals(10L, raf.length())
            raf.seek(3)
            val buffer = ByteArray(5)
            raf.readFully(buffer, 0, 5)
            assertContentEquals(byteArrayOf(0, 9, 8, 7, 0), buffer)
            raf.seek(10)
            assertEquals(-1, raf.read(buffer))
            raf.seek(8)
            assertFailsWith<EOFException> { raf.readFully(ByteArray(5), 0, 5) }
        }
        RandomAccessFile(file.path, "r").use { assertEquals(10L, it.length()) }
        assertFailsWith<IOException> { RandomAccessFile(File(file.parentFile!!, "none"), "r") }
    }

    @Test fun deleteIfExistsToleratesMissingAndRemovesFilesAndEmptyFolders() {
        val dir = tempDir()
        File(dir, "gone").deleteIfExists()
        val f = File(dir, "f"); f.writeText("x"); f.deleteIfExists(); assertFalse(f.exists())
        val d = File(dir, "d"); d.mkdirs(); d.deleteIfExists(); assertFalse(d.exists())
        val full = File(dir, "full"); File(full, "in").mkdirs()
        assertFailsWith<IOException> { full.deleteIfExists() }
    }

    @Test fun moveFileSemantics() {
        val dir = tempDir()
        val a = File(dir, "a").also { it.writeText("A") }
        val b = File(dir, "b").also { it.writeText("B") }
        assertFailsWith<IOException> { moveFile(a, b, replaceExisting = false, atomic = true) }
        assertEquals("B", b.readText()); assertEquals("A", a.readText())
        moveFile(a, b, replaceExisting = true, atomic = true)
        assertFalse(a.exists()); assertEquals("A", b.readText())
        val c = File(dir, "c")
        moveFile(b, c, replaceExisting = false, atomic = false)
        assertEquals("A", c.readText()); assertFalse(b.exists())
    }

    @Test fun canonicalConfinementResolvesDotDotAndSymlinks() {
        val root = tempDir()
        val inside = File(root, "in").also { it.mkdirs() }
        val outside = tempDir()
        File(outside, "secret").writeText("s")
        assertTrue(File(inside, "f").isCanonicallyInside(root))
        assertTrue(root.isCanonicallyInside(root))
        assertFalse(File(inside, "../../escape").isCanonicallyInside(root))
        assertFalse(File(root.path + "-sibling").isCanonicallyInside(root))
        assertEquals(0, symlink(outside.path, File(root, "link").path))
        assertTrue(File(root, "link").isSymbolicLink)
        assertFalse(File(root, "link/secret").isCanonicallyInside(root))
        assertEquals(File(outside, "secret").canonicalPath, File(root, "link/secret").canonicalPath)
    }

    @Test fun tempFilesAndVolumes() {
        val t = createTempFile("fa-", ".tmp")
        assertTrue(t.exists()); assertTrue(t.name.startsWith("fa-") && t.name.endsWith(".tmp"))
        assertEquals(volumeOf(t), volumeOf(tempDirectory()))
        assertTrue(t.usableSpace > 0)
        assertTrue(t.lastModified() > 0)
        t.deleteIfExists()
    }
}
