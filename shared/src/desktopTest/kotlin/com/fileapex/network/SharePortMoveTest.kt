package com.fileapex.network

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** After a failed bind the platform picks another port; a platform that cannot save one must not take the app down. */
class SharePortMoveTest {
    private val previous = ServerLifecycleManager.afterBindFailure

    @After
    fun restore() {
        ServerLifecycleManager.afterBindFailure = previous
    }

    @Test
    fun aPortThatCannotBeSavedEndsTheRetriesAndIsLogged() {
        val fullDisk = IllegalStateException("disk full")
        val logged = mutableListOf<Throwable?>()
        ServerLifecycleManager.afterBindFailure = { throw fullDisk }

        assertFalse(ServerLifecycleManager.movedToAnotherPort(8080) { _, error -> logged += error })
        assertSame(fullDisk, logged.single())
    }

    @Test
    fun theFailedPortIsHandedOverAndTheAnswerPassedOn() {
        val asked = mutableListOf<Int>()
        ServerLifecycleManager.afterBindFailure = { asked += it; true }
        assertTrue(ServerLifecycleManager.movedToAnotherPort(8080) { _, _ -> })
        assertTrue(asked == listOf(8080))

        ServerLifecycleManager.afterBindFailure = null
        assertFalse(ServerLifecycleManager.movedToAnotherPort(8080) { _, _ -> })
    }
}
