package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsFallbackTest {
    private fun dir(): File = Files.createTempDirectory("graphics-fallback").toFile()
    private fun fallback(dir: File, version: String = "1.0") = GraphicsFallback(dir, version)

    @Test
    fun aFirstStartUsesOpenGlAndIsNotProvenYet() {
        val start = fallback(dir()).begin(WindowsGraphicsMode.Automatic, track = true, pid = 10)
        assertEquals("OPENGL", start.renderApi)
        assertFalse(start.proven)
        assertFalse(start.exhausted)
        assertTrue(start.failed.isEmpty())
    }

    @Test
    fun aRendererThatReachedItsFirstFrameIsProvenOnTheNextStart() {
        val d = dir()
        fallback(d).apply { begin(WindowsGraphicsMode.Automatic, true, 10); markHealthy() }
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 11)
        assertEquals("OPENGL", start.renderApi)
        assertTrue(start.proven)
    }

    @Test
    fun anUnprovenRendererThatDiedBeforeItsFirstFrameIsReplacedAtOnce() {
        val d = dir()
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 10)
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 11)
        assertEquals("DIRECT3D", start.renderApi)
        assertEquals(listOf("OPENGL"), start.failed)
    }

    @Test
    fun theChainEndsInSoftwareRenderingAndStaysThereWhenEverythingFailed() {
        val d = dir()
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 1)
        assertEquals("DIRECT3D", fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2).renderApi)
        val software = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 3)
        assertEquals("SOFTWARE_FAST", software.renderApi)
        assertTrue(software.exhausted)
        val again = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 4)
        assertEquals("SOFTWARE_FAST", again.renderApi)
        assertTrue(again.exhausted)
    }

    @Test
    fun aProvenRendererGetsOneRetryBeforeItIsGivenUp() {
        val d = dir()
        fallback(d).apply { begin(WindowsGraphicsMode.Automatic, true, 1); markHealthy() }
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2)
        val retry = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 3)
        assertEquals("OPENGL", retry.renderApi)
        val second = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 4)
        assertEquals("DIRECT3D", second.renderApi)
    }

    @Test
    fun aProvenRendererThatRecoversClearsItsStrike() {
        val d = dir()
        fallback(d).apply { begin(WindowsGraphicsMode.Automatic, true, 1); markHealthy() }
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2)
        fallback(d).apply { begin(WindowsGraphicsMode.Automatic, true, 3); markHealthy() }
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 4)
        assertEquals("OPENGL", fallback(d).begin(WindowsGraphicsMode.Automatic, true, 5).renderApi)
    }

    @Test
    fun theUsersChoiceStartsTheChainAndTheRestFollowInOrder() {
        val d = dir()
        assertEquals("DIRECT3D", fallback(d).begin(WindowsGraphicsMode.Direct3D, true, 1).renderApi)
        assertEquals("OPENGL", fallback(d).begin(WindowsGraphicsMode.Direct3D, true, 2).renderApi)
        assertEquals("SOFTWARE_FAST", fallback(d).begin(WindowsGraphicsMode.Direct3D, true, 3).renderApi)
    }

    @Test
    fun changingTheChoiceInSettingsForgetsEveryFailure() {
        val d = dir()
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 1)
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2)
        fallback(d).reset()
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 3)
        assertEquals("OPENGL", start.renderApi)
        assertTrue(start.failed.isEmpty())
    }

    @Test
    fun aNewAppVersionTriesTheFailedRenderersAgain() {
        val d = dir()
        fallback(d, "1.0").begin(WindowsGraphicsMode.Automatic, true, 1)
        assertEquals("DIRECT3D", fallback(d, "1.0").begin(WindowsGraphicsMode.Automatic, true, 2).renderApi)
        assertEquals("OPENGL", fallback(d, "1.1").begin(WindowsGraphicsMode.Automatic, true, 3).renderApi)
    }

    @Test
    fun aStartAtSignInLeavesNoPendingMarkBecauseAMinimizedWindowDrawsNothing() {
        val d = dir()
        fallback(d).begin(WindowsGraphicsMode.Automatic, track = false, pid = 1)
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2)
        assertEquals("OPENGL", start.renderApi)
        assertTrue(start.failed.isEmpty())
    }

    @Test
    fun aCleanExitBeforeTheFirstFrameIsNotAFailure() {
        val d = dir()
        fallback(d).apply { begin(WindowsGraphicsMode.Automatic, true, 1); markCleanExit() }
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 2)
        assertEquals("OPENGL", start.renderApi)
        assertFalse(start.proven)
        assertTrue(start.failed.isEmpty())
    }

    @Test
    fun theWatcherCountsADeadProcessOnceAndTheNextStartDoesNotCountItAgain() {
        val d = dir()
        fallback(d).begin(WindowsGraphicsMode.Automatic, true, 10)
        assertFalse(fallback(d).settleDeadProcess(99))
        assertTrue(fallback(d).settleDeadProcess(10))
        assertFalse(fallback(d).settleDeadProcess(10))
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 11)
        assertEquals("DIRECT3D", start.renderApi)
        assertEquals(listOf("OPENGL"), start.failed)
    }

    @Test
    fun pendingIsOnlyReportedForTheProcessThatWroteIt() {
        val d = dir()
        val f = fallback(d)
        f.begin(WindowsGraphicsMode.Automatic, true, 10)
        assertTrue(f.isPending(10))
        assertFalse(f.isPending(11))
        f.markHealthy()
        assertFalse(f.isPending(10))
    }

    @Test
    fun anUnreadableStateFileMeansNothingFailedYet() {
        val d = dir()
        File(d, GraphicsFallback.FILE_NAME).writeBytes(byteArrayOf(0, -1, 7, 61, 61))
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 1)
        assertEquals("OPENGL", start.renderApi)
        assertTrue(start.failed.isEmpty())
    }

    @Test
    fun aLauncherOrEnvironmentRendererWinsAndIsNotTracked() {
        val d = dir()
        val start = fallback(d).begin(WindowsGraphicsMode.Automatic, true, 1, forced = "SOFTWARE_COMPAT")
        assertEquals("SOFTWARE_COMPAT", start.renderApi)
        assertTrue(start.exhausted)
        assertFalse(fallback(d).isPending(1))
    }
}
