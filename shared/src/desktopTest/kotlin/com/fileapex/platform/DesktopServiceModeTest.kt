package com.fileapex.platform

import com.fileapex.domain.launch.DesktopLaunchRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who may start, hand work to or refuse a headless owner. A window owner and a headless owner answer launch requests differently. */
class DesktopServiceModeTest {
    private fun request(args: List<String> = emptyList(), activate: Boolean = true) = DesktopLaunchRequest(args = args, cwd = "/tmp", activate = activate)

    private class Recorder(private val offerResult: Boolean = true, private val windowResult: Boolean = true) {
        val offered = mutableListOf<DesktopLaunchRequest>()
        var windowOpens = 0
        val opened = mutableListOf<DesktopLaunchRequest>()
        val revealed = mutableListOf<DesktopLaunchRequest>()
        val reveal: (DesktopLaunchRequest) -> Unit = { revealed += it }
        val offer: (DesktopLaunchRequest) -> Boolean = { offered += it; offerResult }
        val openWindow: (DesktopLaunchRequest) -> Boolean = { opened += it; windowOpens++; windowResult }
    }

    @Test
    fun theFlagIsRecognisedOnlyAsAWholeArgument() {
        assertTrue(DesktopServiceMode.isRequested(arrayOf("--headless")))
        assertTrue(DesktopServiceMode.isRequested(arrayOf("--HEADLESS")))
        assertFalse(DesktopServiceMode.isRequested(arrayOf("--headless-ish")))
        assertFalse(DesktopServiceMode.isRequested(arrayOf("send", "headless")))
        assertFalse(DesktopServiceMode.isRequested(emptyArray()))
    }

    @Test
    fun aWindowOwnerRefusesAHeadlessStartAndPassesEverythingElseOn() {
        val recorder = Recorder()
        val receive = DesktopServiceMode.windowOwnerReceive(recorder.offer)

        assertFalse(receive(request(args = listOf("--headless"))))
        assertTrue(recorder.offered.isEmpty())

        val normal = request(args = listOf("fileapex://friend/x"))
        assertTrue(receive(normal))
        assertEquals(listOf(normal), recorder.offered)
    }

    @Test
    fun aHeadlessOwnerAcceptsASecondHeadlessStartWithoutDoingAnything() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request(args = listOf("--headless"))))

        assertTrue(recorder.offered.isEmpty())
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun aStartAtSignInLeavesAHeadlessOwnerHeadless() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request(activate = false)))

        assertTrue(recorder.offered.isEmpty())
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun aNormalLaunchQueuesTheRequestAndThenOpensTheWindow() {
        val order = mutableListOf<String>()
        val receive = DesktopServiceMode.headlessOwnerReceive({ order += "offer"; true }, { _ -> order += "window"; true }, { order += "reveal" })

        assertTrue(receive(request()))

        assertEquals(listOf("offer", "window", "reveal"), order)
    }

    @Test
    fun aLaunchCarryingALinkOrFileOpensTheWindowEvenWithoutActivation() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request(args = listOf("fileapex://friend/x"), activate = false)))

        assertEquals(1, recorder.offered.size)
        assertEquals(1, recorder.windowOpens)
    }

    @Test
    fun aRelaunchRevealsAWindowThatIsAlreadyOpenButHiddenInTheTray() {
        val recorder = Recorder()
        val asked = request()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(asked))

        assertEquals(listOf(asked), recorder.revealed)
    }

    @Test
    fun aLinkLaunchWithoutActivationQueuesAndOpensButDoesNotStealFocus() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request(args = listOf("fileapex://friend/x"), activate = false)))

        assertTrue(recorder.revealed.isEmpty())
    }

    @Test
    fun nothingIsRevealedForARefusedLaunch() {
        val windowRefused = Recorder(windowResult = false)
        assertFalse(DesktopServiceMode.headlessOwnerReceive(windowRefused.offer, windowRefused.openWindow, windowRefused.reveal)(request()))
        assertTrue(windowRefused.revealed.isEmpty())

        val queueRefused = Recorder(offerResult = false)
        assertFalse(DesktopServiceMode.headlessOwnerReceive(queueRefused.offer, queueRefused.openWindow, queueRefused.reveal)(request()))
        assertTrue(queueRefused.revealed.isEmpty())
    }

    @Test
    fun theWindowIsOpenedWithTheRequestThatAskedForIt() {
        val recorder = Recorder()
        val asked = DesktopLaunchRequest(args = emptyList(), cwd = "/tmp", activate = true, display = mapOf("DISPLAY" to ":0"))

        DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(asked)

        assertEquals(listOf(asked), recorder.opened)
    }

    @Test
    fun whenNoWindowCanBeOpenedTheLaunchIsRefusedNotSilentlyDropped() {
        val recorder = Recorder(windowResult = false)

        assertFalse(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request()))
    }

    @Test
    fun aRefusedRequestIsNotQueuedForAWindowThatWillNeverCome() {
        val recorder = Recorder(offerResult = false)

        assertFalse(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow, recorder.reveal)(request()))
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun theServiceRunsOnLinuxAndMacOnly() {
        assertTrue(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.Linux))
        assertTrue(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.MacOs))
        assertFalse(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.Windows))
    }

    @Test
    fun aNormalLaunchRunsAsTheServiceOnlyOnLinuxOrMacWithTheServiceEnabled() {
        val linux = DesktopPlatformPaths.DesktopOs.Linux
        assertTrue(DesktopServiceMode.launchAsService(emptyArray(), linux, serviceEnabled = true))
        assertTrue(DesktopServiceMode.launchAsService(arrayOf("/home/u/a.txt"), linux, serviceEnabled = true))
        assertFalse(DesktopServiceMode.launchAsService(emptyArray(), linux, serviceEnabled = false))
        assertTrue(DesktopServiceMode.launchAsService(emptyArray(), DesktopPlatformPaths.DesktopOs.MacOs, serviceEnabled = true))
        assertFalse(DesktopServiceMode.launchAsService(emptyArray(), DesktopPlatformPaths.DesktopOs.Windows, serviceEnabled = true))
    }

    @Test
    fun aCliWordIsNeverTurnedIntoAServiceStart() {
        assertFalse(DesktopServiceMode.launchAsService(arrayOf("devices"), DesktopPlatformPaths.DesktopOs.Linux, serviceEnabled = true, isCli = true))
    }
}
