package com.fileapex.platform

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopHeadlessTest {
    private val steps = mutableListOf<String>()
    private val shutdowns = AtomicInteger()

    private fun headless(
        awaitServices: suspend () -> Unit = { steps += "services" },
        startShareServer: () -> Unit = { steps += "server" },
        startPresence: suspend () -> Unit = { steps += "presence" },
        startCliIpc: () -> Unit = { steps += "ipc" },
        announceReady: () -> Unit = { steps += "ready" }
    ) = DesktopHeadless(awaitServices, startShareServer, startPresence, startCliIpc, announceReady = announceReady) { shutdowns.incrementAndGet(); steps += "shutdown" }

    private fun runInThread(headless: DesktopHeadless, done: CountDownLatch, failure: MutableList<Throwable> = mutableListOf()): Thread =
        Thread { try { headless.run() } catch (t: Throwable) { failure += t } finally { done.countDown() } }.apply { isDaemon = true; start() }

    @Test
    fun servicesAreReadyBeforeTheServerPresenceAndTheCliAreStarted() {
        val service = headless()
        val done = CountDownLatch(1)
        runInThread(service, done)
        while ("ready" !in steps) Thread.sleep(10)

        assertEquals(listOf("services", "server", "presence", "ipc", "ready"), steps)
        service.requestStop()
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun stoppingRunsTheShutdownOnceAndRunReturns() {
        val service = headless()
        val done = CountDownLatch(1)
        runInThread(service, done)
        while ("ipc" !in steps) Thread.sleep(10)

        service.requestStop()
        service.requestStop()

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, shutdowns.get())
        assertEquals("shutdown", steps.last())
    }

    @Test
    fun aStopRequestedBeforeTheStartStillEndsTheRunAndShutsDown() {
        val service = headless()
        service.requestStop()
        val done = CountDownLatch(1)
        runInThread(service, done)

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, shutdowns.get())
    }

    @Test
    fun aServiceThatFailsToComeUpIsShutDownAndTheFailureIsNotSwallowed() {
        val service = headless(awaitServices = { throw IllegalStateException("database unavailable") })
        val failure = mutableListOf<Throwable>()
        val done = CountDownLatch(1)
        runInThread(service, done, failure)

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, shutdowns.get())
        assertEquals(listOf("shutdown"), steps)
        assertTrue(failure.single() is IllegalStateException)
    }

    @Test
    fun stopAndWaitReturnsOnlyAfterTheShutdownHasFinished() {
        val release = CountDownLatch(1)
        val service = DesktopHeadless({ }, { }, { }, { }) { release.await(5, TimeUnit.SECONDS); shutdowns.incrementAndGet() }
        val done = CountDownLatch(1)
        runInThread(service, done)
        Thread.sleep(100)

        val waiter = Thread { assertTrue(service.stopAndWait(5_000)) }.apply { start() }
        Thread.sleep(200)
        assertTrue(waiter.isAlive)
        assertEquals(0, shutdowns.get())
        release.countDown()
        waiter.join(5_000)

        assertFalse(waiter.isAlive)
        assertEquals(1, shutdowns.get())
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun stopAndWaitGivesUpAfterTheTimeoutWhenTheShutdownHangs() {
        val release = CountDownLatch(1)
        val service = DesktopHeadless({ }, { }, { }, { }) { release.await(5, TimeUnit.SECONDS) }
        runInThread(service, CountDownLatch(1))
        Thread.sleep(100)

        assertFalse(service.stopAndWait(200))
        release.countDown()
    }

    @Test
    fun theHeadlessCodeNeverReachesTheWindowToolkitOrTheTray() {
        val forbidden = listOf(
            "androidx.compose", "java.awt", "javax.swing", "DesktopTraySupport", "DesktopMacTrayBridge", "DesktopAppIcon",
            "DesktopUriHandler", "DesktopClipboard", "DesktopMacWindowChrome", "MacLaunchSplash"
        )
        listOf("DesktopHeadless.kt", "DesktopBootstrap.kt", "DesktopServiceMode.kt").forEach { name ->
            val file = File("src/desktopMain/kotlin/com/fileapex/platform/$name")
            assertTrue("$name is missing", file.isFile)
            val code = com.fileapex.data.seal.PlainWriteScan.codeOnly(file.readText())
            forbidden.forEach { word -> assertFalse("$name reaches $word", code.contains(word)) }
        }
    }
}
