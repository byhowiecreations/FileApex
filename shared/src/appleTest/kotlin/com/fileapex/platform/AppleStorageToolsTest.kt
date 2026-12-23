package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.tempDirectory
import com.fileapex.io.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

class AppleStorageToolsTest {
    private val root = File(tempDirectory(), "fa-storage-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    init { root.mkdirs() }

    @AfterTest fun clean() { deleteTree(root.path) }

    private val abcDigest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val abDigest = "fb8e20fc2e4c3f248c60c39bd652f3c1347298bb977b8b4d5903b85055620603"

    @Test fun theDigestOfAWholeFileOrItsFirstBytes() {
        val file = File(root, "a.txt").also { it.writeText("abc") }
        assertEquals(abcDigest, fileDigest(file.path, -1))
        assertEquals(abDigest, fileDigest(file.path, 2))
        assertEquals(abcDigest, fileDigest(file.path, 100))
    }

    @Test fun anUnreadablePathHasNoDigest() {
        assertNull(fileDigest(File(root, "missing").path, -1))
    }

    @Test fun pathInfoSaysFileOrFolderAndSizeOrNothing() {
        val file = File(root, "a.txt").also { it.writeText("abc") }
        assertEquals(LocalPathInfo(false, 3), localPathInfo(file.path))
        assertEquals(LocalPathInfo(true, 0), localPathInfo(root.path))
        assertNull(localPathInfo(File(root, "missing").path))
    }

    @Test fun theStorageToolsAreOfferedBecauseTheAppKeepsItsOwnTrash() {
        assertTrue(storageToolsSupported())
    }
}
