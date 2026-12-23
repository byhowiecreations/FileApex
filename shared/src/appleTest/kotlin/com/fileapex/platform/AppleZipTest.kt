package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.isDirectory
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.readBytes
import com.fileapex.io.readText
import com.fileapex.io.tempDirectory
import com.fileapex.io.writeBytes
import com.fileapex.io.writeText
import com.fileapex.util.Base64Std
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppleZipTest {
    private val root = File(tempDirectory(), "fa-zip-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    init { root.mkdirs() }

    @AfterTest fun clean() { deleteTree(root.path) }

    private fun archive(name: String, base64: String): File = File(root, name).also { it.writeBytes(Base64Std.decode(base64)) }

    // Made with Python zipfile, so the reader is checked against another writer.
    private val normal = "UEsDBBQAAAAIAAAAIQBqOeDQBwAAAAUAAAAFAAAAYS50eHRLzCnISAQAUEsDBBQAAAAAAAAAIQAAAAAAAAAAAAAAAAAEAAAAZGlyL1BLAwQUAAAACAAAACEAkDygzRsAAACgDwAADQAAAGRpci9zdWIvYi50eHTtw0EJAAAIBLCsHtjg+mMMPxss24mqqqr6+gBQSwMEFAAAAAgAAAAhAAAAAAACAAAAAAAAAAkAAABlbXB0eS50eHQDAFBLAQIUAxQAAAAIAAAAIQBqOeDQBwAAAAUAAAAFAAAAAAAAAAAAAACAAQAAAABhLnR4dFBLAQIUAxQAAAAAAAAAIQAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAACAASoAAABkaXIvUEsBAhQDFAAAAAgAAAAhAJA8oM0bAAAAoA8AAA0AAAAAAAAAAAAAAIABTAAAAGRpci9zdWIvYi50eHRQSwECFAMUAAAACAAAACEAAAAAAAIAAAAAAAAACQAAAAAAAAAAAAAAgAGSAAAAZW1wdHkudHh0UEsFBgAAAAAEAAQA1wAAALsAAAAAAA=="
    private val streamed = "UEsDBBQACAAIAAAAIQAAAAAAAAAAAAAAAAAFAAAAcy50eHQrLilKTcxNTSkepQcFDQBQSwcId5Yv6g8AAACQAQAAUEsDBBQACAAIAAAAIQAAAAAAAAAAAAAAAAAHAAAAdC91LnR4dKsAAFBLBwiDFtyMAwAAAAEAAABQSwECFAMUAAgACAAAACEAd5Yv6g8AAACQAQAABQAAAAAAAAAAAAAAgAEAAAAAcy50eHRQSwECFAMUAAgACAAAACEAgxbcjAMAAAABAAAABwAAAAAAAAAAAAAAgAFCAAAAdC91LnR4dFBLBQYAAAAAAgACAGgAAAB6AAAAAAA="
    private val escaping = "UEsDBBQAAAAIAAAAIQD7OSuCBQAAAAMAAAALAAAALi4vZXZpbC50eHRLSkwBAFBLAQIUAxQAAAAIAAAAIQD7OSuCBQAAAAMAAAALAAAAAAAAAAAAAACAAQAAAAAuLi9ldmlsLnR4dFBLBQYAAAAAAQABADkAAAAuAAAAAAA="
    private val stored = "UEsDBBQAAAAAAAAAIQARVdeZCwAAAAsAAAAJAAAAcGxhaW4udHh0c3RvcmVkIGRhdGFQSwECFAMUAAAAAAAAACEAEVXXmQsAAAALAAAACQAAAAAAAAAAAAAAgAEAAAAAcGxhaW4udHh0UEsFBgAAAAABAAEANwAAADIAAAAAAA=="

    @Test fun deflatedFilesFoldersAndEmptyFilesAreExtracted() {
        val out = File(unzipLocalEntry(archive("bundle.zip", normal).path))
        assertEquals("alpha", File(out, "a.txt").readText())
        assertEquals("beta".repeat(1000), File(out, "dir/sub/b.txt").readText())
        assertEquals("", File(out, "empty.txt").readText())
        assertEquals("bundle", out.path.substringAfterLast('/'))
    }

    @Test fun entriesWrittenWithADataDescriptorAreExtracted() {
        val out = File(unzipLocalEntry(archive("s.zip", streamed).path))
        assertEquals("streamed".repeat(50), File(out, "s.txt").readText())
        assertEquals("x", File(out, "t/u.txt").readText())
    }

    @Test fun storedEntriesAreExtracted() {
        val out = File(unzipLocalEntry(archive("plain.zip", stored).path))
        assertEquals("stored data", File(out, "plain.txt").readText())
    }

    @Test fun anExistingFolderOfTheSameNameIsKept() {
        val zip = archive("bundle.zip", normal)
        File(root, "bundle").mkdirs()
        val out = unzipLocalEntry(zip.path)
        assertEquals("bundle (2)", out.substringAfterLast('/'))
    }

    @Test fun anEntryThatEscapesTheFolderIsRefusedAndNothingIsLeft() {
        val zip = archive("evil.zip", escaping)
        assertFailsWith<ArchiveRefusedException> { unzipLocalEntry(zip.path) }
        assertFalse(File(root, "evil").exists())
        assertFalse(File(root.path.substringBeforeLast('/'), "evil.txt").exists())
    }

    @Test fun aCompressionBombIsRefusedByTheRatio() {
        val source = File(root, "zeros.bin").also { it.writeBytes(ByteArray(8 shl 20)) }
        val zip = zipLocalEntries(listOf(source.path), root.path, "bomb")
        assertFailsWith<ArchiveRefusedException> { extractZipSafely(File(zip), ZipExtractLimits(), Long.MAX_VALUE) }
        assertFalse(File(root, "bomb").exists())
    }

    @Test fun theSizeLimitsCountTheBytesActuallyWritten() {
        val source = File(root, "data.bin").also { it.writeBytes(ByteArray(40_000) { (it * 31).toByte() }) }
        val zip = File(zipLocalEntries(listOf(source.path), root.path, "big"))
        assertFailsWith<ArchiveRefusedException> { extractZipSafely(zip, ZipExtractLimits(maxEntryBytes = 10_000), Long.MAX_VALUE) }
        assertFailsWith<ArchiveRefusedException> { extractZipSafely(zip, ZipExtractLimits(maxTotalBytes = 10_000), Long.MAX_VALUE) }
        assertFailsWith<ArchiveRefusedException> { extractZipSafely(zip, ZipExtractLimits(maxEntries = 0), Long.MAX_VALUE) }
        assertFailsWith<ArchiveRefusedException> { extractZipSafely(zip, ZipExtractLimits(), 1L) }
    }

    @Test fun aCorruptedEntryFailsItsChecksum() {
        val bytes = Base64Std.decode(normal)
        val mangled = bytes.copyOf()
        mangled[35] = (mangled[35].toInt() xor 0x55).toByte()
        val file = File(root, "bad.zip").also { it.writeBytes(mangled) }
        assertFailsWith<ArchiveRefusedException> { unzipLocalEntry(file.path) }
        assertFalse(File(root, "bad").exists())
    }

    @Test fun aFileThatIsNotAZipIsRefused() {
        val file = File(root, "no.zip").also { it.writeText("this is not an archive at all") }
        assertFailsWith<ArchiveRefusedException> { unzipLocalEntry(file.path) }
    }

    @Test fun whatIsZippedComesBackIdentical() {
        val folder = File(root, "pack").also { it.mkdirs() }
        File(folder, "one.txt").writeText("first file")
        File(folder, "sub").mkdirs()
        val binary = ByteArray(300_000) { (it * 7 + it / 251).toByte() }
        File(folder, "sub/two.bin").writeBytes(binary)
        File(folder, "empty").writeText("")
        val single = File(root, "single.txt").also { it.writeText("single") }
        val zip = zipLocalEntries(listOf(folder.path, single.path), root.path, "mix")
        assertEquals("mix.zip", zip.substringAfterLast('/'))
        val out = File(unzipLocalEntry(zip))
        assertEquals("first file", File(out, "pack/one.txt").readText())
        assertContentEquals(binary, File(out, "pack/sub/two.bin").readBytes())
        assertEquals("", File(out, "pack/empty").readText())
        assertEquals("single", File(out, "single.txt").readText())
        assertTrue(File(out, "pack/sub").isDirectory)
    }

    @Test fun aSecondArchiveGetsAFreeNameAndNoPartFileStays() {
        val source = File(root, "a.txt").also { it.writeText("a") }
        val first = zipLocalEntries(listOf(source.path), root.path, "pack")
        val second = zipLocalEntries(listOf(source.path), root.path, "pack")
        assertEquals("pack.zip", first.substringAfterLast('/'))
        assertEquals("pack (1).zip", second.substringAfterLast('/'))
        assertFalse(File(root, "pack.zip.part").exists())
    }
}
