package com.fileapex.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Two sends of one exported original: the end of the first must never remove the file the second is about to read. */
class LocalFileLeaseTest {
    private val steps = ArrayList<String>()

    private suspend fun lease(prepare: suspend (String) -> Unit = { steps += "prepare" }, block: suspend () -> Unit = { steps += "send" }) =
        withLocalFile("/c/a.jpg", prepare, hold = { steps += "hold" }, release = { steps += "release" }, block = block)

    @Test fun theFileIsHeldBeforeItIsMadeReady() = runBlocking {
        lease()
        assertEquals(listOf("hold", "prepare", "send", "release"), steps)
    }

    @Test fun aFileThatCannotBeMadeReadyIsLetGoAgain() = runBlocking<Unit> {
        assertFailsWith<IllegalStateException> { lease(prepare = { error("gone") }) }
        assertEquals(listOf("hold", "release"), steps)
    }

    @Test fun removalRunsOnlyWhenNobodyHoldsTheFile() {
        val leases = PhotosCacheLeases()
        var removed = 0
        leases.hold("/c/a.jpg")
        leases.hold("/c/a.jpg")
        assertFalse(leases.release("/c/a.jpg") { removed++ })
        leases.ifFree("/c/a.jpg") { removed++ }
        assertEquals(0, removed)
        assertTrue(leases.release("/c/a.jpg") { removed++ })
        assertEquals(1, removed)
        leases.ifFree("/c/a.jpg") { removed++ }
        assertEquals(2, removed)
    }
}
