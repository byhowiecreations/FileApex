package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.deleteIfExists
import com.fileapex.io.exists
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrashLocalEntriesTest {
    private fun temp() = File(NSTemporaryDirectory() + NSUUID().UUIDString + ".txt").also { it.writeBytes(byteArrayOf(1, 2, 3)) }

    @Test fun aTrashedFileIsGoneFromItsFolderAndTheCallReportsItIsDone() {
        val file = temp()
        assertTrue(trashLocalEntries(listOf(file.path)))
        assertFalse(file.exists())
    }

    @Test fun aPathThatNoLongerExistsIsSkippedNotAnError() {
        val file = temp().also { it.deleteIfExists() }
        assertTrue(trashLocalEntries(listOf(file.path)))
    }

    @Test fun theQuietVariantRemovesTheFileToo() {
        val file = temp()
        trashLocalEntriesQuietly(listOf(file.path))
        assertFalse(file.exists())
    }

    @Test fun anEmptyListIsDone() {
        assertEquals(true, trashLocalEntries(emptyList()))
    }
}
