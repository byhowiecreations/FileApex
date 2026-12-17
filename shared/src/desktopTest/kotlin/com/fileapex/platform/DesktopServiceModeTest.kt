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

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(request(args = listOf("--headless"))))

        assertTrue(recorder.offered.isEmpty())
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun aStartAtSignInLeavesAHeadlessOwnerHeadless() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(request(activate = false)))

        assertTrue(recorder.offered.isEmpty())
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun aNormalLaunchQueuesTheRequestAndThenOpensTheWindow() {
        val order = mutableListOf<String>()
        val receive = DesktopServiceMode.headlessOwnerReceive({ order += "offer"; true }, { _ -> order += "window"; true })

        assertTrue(receive(request()))

        assertEquals(listOf("offer", "window"), order)
    }

    @Test
    fun aLaunchCarryingALinkOrFileOpensTheWindowEvenWithoutActivation() {
        val recorder = Recorder()

        assertTrue(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(request(args = listOf("fileapex://friend/x"), activate = false)))

        assertEquals(1, recorder.offered.size)
        assertEquals(1, recorder.windowOpens)
    }

    @Test
    fun theWindowIsOpenedWithTheRequestThatAskedForIt() {
        val recorder = Recorder()
        val asked = DesktopLaunchRequest(args = emptyList(), cwd = "/tmp", activate = true, display = mapOf("DISPLAY" to ":0"))

        DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(asked)

        assertEquals(listOf(asked), recorder.opened)
    }

    @Test
    fun whenNoWindowCanBeOpenedTheLaunchIsRefusedNotSilentlyDropped() {
        val recorder = Recorder(windowResult = false)

        assertFalse(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(request()))
    }

    @Test
    fun aRefusedRequestIsNotQueuedForAWindowThatWillNeverCome() {
        val recorder = Recorder(offerResult = false)

        assertFalse(DesktopServiceMode.headlessOwnerReceive(recorder.offer, recorder.openWindow)(request()))
        assertEquals(0, recorder.windowOpens)
    }

    @Test
    fun theServiceRunsOnLinuxOnly() {
        assertTrue(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.Linux))
        assertFalse(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.MacOs))
        assertFalse(DesktopServiceMode.supportedOn(DesktopPlatformPaths.DesktopOs.Windows))
    }

    @Test
    fun aNormalLaunchRunsAsTheServiceOnlyOnLinuxWithTheServiceEnabled() {
        val linux = DesktopPlatformPaths.DesktopOs.Linux
        assertTrue(DesktopServiceMode.launchAsService(emptyArray(), linux, serviceEnabled = true))
        assertTrue(DesktopServiceMode.launchAsService(arrayOf("/home/u/a.txt"), linux, serviceEnabled = true))
        assertFalse(DesktopServiceMode.launchAsService(emptyArray(), linux, serviceEnabled = false))
        assertFalse(DesktopServiceMode.launchAsService(emptyArray(), DesktopPlatformPaths.DesktopOs.MacOs, serviceEnabled = true))
        assertFalse(DesktopServiceMode.launchAsService(emptyArray(), DesktopPlatformPaths.DesktopOs.Windows, serviceEnabled = true))
    }

    @Test
    fun aCliWordIsNeverTurnedIntoAServiceStart() {
        assertFalse(DesktopServiceMode.launchAsService(arrayOf("devices"), DesktopPlatformPaths.DesktopOs.Linux, serviceEnabled = true, isCli = true))
    }
}
