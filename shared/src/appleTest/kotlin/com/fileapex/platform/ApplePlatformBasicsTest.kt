package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.createTempFile
import com.fileapex.io.deleteIfExists
import com.fileapex.io.isDirectory
import com.fileapex.io.name
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import com.fileapex.util.sha256Hex
import com.fileapex.util.sha256HexFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApplePlatformBasicsTest {
    @Test fun clockIsTheCurrentEpoch() {
        val now = currentTimeMillis()
        assertTrue(now > 1_700_000_000_000L, "epoch ms was $now")
        assertTrue(currentTimeMillis() >= now)
    }

    @Test fun formatDecimalRoundsAndRejectsAbsurdDigits() {
        assertEquals("1.3", formatDecimal(1.25, 1))
        assertEquals("1", formatDecimal(0.9, 0))
        assertEquals("1024.0", formatDecimal(1024.0, 1))
        assertEquals("-3.14", formatDecimal(-3.14159, 2))
        assertFailsWith<IllegalArgumentException> { formatDecimal(1.0, -1) }
        assertFailsWith<IllegalArgumentException> { formatDecimal(1.0, 12) }
    }

    @Test fun base64DecodesPaddedAndRejectsGarbage() {
        assertEquals("hi", decodeBase64Bytes(" aGk= ")!!.decodeToString())
        assertNull(decodeBase64Bytes("%%%"))
    }

    @Test fun generatedDeviceIdsAreUniqueUuids() {
        val a = generateDeviceId()
        assertEquals(36, a.length)
        assertNotEquals(a, generateDeviceId())
    }

    @Test fun storageRootsAndDownloadsExistInTheSandbox() {
        assertTrue(File(defaultStorageRoot()).isDirectory)
        val downloads = File(defaultDownloadsDir())
        assertTrue(downloads.isDirectory)
        assertEquals(File(defaultStorageRoot()).path, downloads.path)
        assertTrue(platformDeviceName().isNotBlank())
    }

    @Test fun fileHashMatchesTheInMemoryHash() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val file = createTempFile("fa-hash", ".bin")
        file.writeBytes(data)
        assertEquals(sha256Hex(data), sha256HexFile(file.path))
        file.deleteIfExists()
    }

    @Test fun hostFacts() {
        assertEquals(1000, hostFileSizeBase())
        isTransferLowPowerMode()
    }
}
