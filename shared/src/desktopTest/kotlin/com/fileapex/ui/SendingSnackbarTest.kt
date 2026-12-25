package com.fileapex.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.fileapex.domain.transfer.TransferActivityGuard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The transfer banner covers the snackbar, so a "Sending to" message must never be up at the same time. */
class SendingSnackbarTest {

    @Before
    @After
    fun noTransferRunning() = TransferActivityGuard.reset()

    private class Harness(bannerShown: Boolean) : AutoCloseable {
        val host = SnackbarHostState()
        @Volatile var shown = false
        private var nanos = 0L
        private val scene = ImageComposeScene(width = 300, height = 200, density = Density(1f)) {
            SendingSnackbar(message = MESSAGE, host = host, progressShownElsewhere = bannerShown, onShown = { shown = true })
        }
        val message: String? get() = host.currentSnackbarData?.visuals?.message

        fun renderUntil(limitMs: Long, done: () -> Boolean): Boolean {
            val end = System.currentTimeMillis() + limitMs
            while (System.currentTimeMillis() < end) {
                scene.render(nanos)
                nanos += 16_000_000L
                if (done()) return true
                Thread.sleep(16)
            }
            return done()
        }

        override fun close() = scene.close()
    }

    private fun startTransfer() = TransferActivityGuard.beginTransfer(fileName = "a.mp4", destinationDeviceName = "My iPad", deviceId = "d1")

    @Test
    fun itStaysAwayWhileTheBannerShowsTheTransfer() {
        startTransfer()
        Harness(bannerShown = true).use { h ->
            assertTrue(h.renderUntil(2_000) { h.shown || h.message != null })
            assertNull(h.message)
            assertTrue("the message was not marked as handled", h.shown)
        }
    }

    @Test
    fun itGoesAwayWhenTheTransferStartsLate() {
        Harness(bannerShown = true).use { h ->
            assertTrue("nothing was shown for a send that is waiting", h.renderUntil(2_000) { h.message == MESSAGE })
            startTransfer()
            assertTrue("the message stayed under the banner", h.renderUntil(1_000) { h.message == null })
            assertTrue(h.renderUntil(1_000) { h.shown })
        }
    }

    @Test
    fun itShowsWhereThereIsNoBanner() {
        startTransfer()
        Harness(bannerShown = false).use { h ->
            assertTrue(h.renderUntil(1_000) { h.message != null })
            assertEquals(MESSAGE, h.message)
        }
    }

    private companion object {
        const val MESSAGE = "Sending to My iPad"
    }
}
