package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsWatcherTest {
    private fun dir(): File = Files.createTempDirectory("graphics-watcher").toFile()

    private class Harness(val dir: File) {
        val fallback = GraphicsFallback(dir, "1.0")
        val relaunches = mutableListOf<List<String>>()
        val notes = mutableListOf<String>()
        var clock = 0L
        var alive = true
        val watcher = GraphicsWatcher(
            fallback = fallback,
            isAlive = { alive },
            relaunch = { relaunches += it },
            record = { notes += it },
            now = { clock },
            sleep = { clock += it },
            timeoutMs = 60_000,
            pollMs = 250,
            crashReport = { null },
        )
    }

    @Test
    fun aProcessThatDiesBeforeItsFirstFrameIsRelaunchedWithItsArguments() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 10)
        h.alive = false
        h.watcher.watch(10, listOf("--autostart"))
        assertEquals(listOf(listOf("--autostart")), h.relaunches)
        assertEquals("DIRECT3D", GraphicsFallback(h.dir, "1.0").begin(WindowsGraphicsMode.Automatic, true, 11).renderApi)
    }

    @Test
    fun aProcessThatReachedItsFirstFrameIsLeftAlone() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 10)
        h.fallback.markHealthy()
        h.alive = false
        h.watcher.watch(10, emptyList())
        assertTrue(h.relaunches.isEmpty())
    }

    @Test
    fun aProcessThatBecomesHealthyWhileWatchedEndsTheWatchWithoutARelaunch() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 10)
        var polls = 0
        val watcher = GraphicsWatcher(h.fallback, { true }, { h.relaunches += it }, { h.notes += it }, { h.clock }, { h.clock += it; if (++polls == 3) h.fallback.markHealthy() }, 60_000, 250) { null }
        watcher.watch(10, emptyList())
        assertTrue(h.relaunches.isEmpty())
        assertEquals(3, polls)
    }

    @Test
    fun aProcessThatIsStillStartingWhenTheWatchTimesOutIsLeftAlone() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 10)
        h.watcher.watch(10, emptyList())
        assertTrue(h.relaunches.isEmpty())
        assertTrue(h.clock >= 60_000)
    }

    @Test
    fun nothingIsRelaunchedWhenEveryRendererHasFailed() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 1)
        GraphicsFallback(h.dir, "1.0").begin(WindowsGraphicsMode.Automatic, true, 2)
        GraphicsFallback(h.dir, "1.0").begin(WindowsGraphicsMode.Automatic, true, 3)
        h.alive = false
        h.watcher.watch(3, emptyList())
        assertTrue(h.relaunches.isEmpty())
        assertTrue(h.notes.any { it.contains("no renderer left") })
    }

    @Test
    fun aCrashReportFoundForTheDeadProcessIsNoted() {
        val h = Harness(dir())
        h.fallback.begin(WindowsGraphicsMode.Automatic, true, 10)
        h.alive = false
        val watcher = GraphicsWatcher(h.fallback, { false }, { h.relaunches += it }, { h.notes += it }, { h.clock }, { h.clock += it }, 60_000, 250) { "problematic frame: C [ig9icd64.dll+0x1234]" }
        watcher.watch(10, emptyList())
        assertTrue(h.notes.any { it.contains("ig9icd64.dll") })
    }

    @Test
    fun theCrashReportFinderCopiesTheJvmErrorFileIntoTheAppDataFolderAndReadsTheProblematicFrame() {
        val searched = dir()
        val appData = dir()
        File(searched, "hs_err_pid77.log").writeText("#\n# A fatal error has been detected by the Java Runtime Environment:\n# Problematic frame:\n# C  [ig9icd64.dll+0x1234]\n#\n")
        File(searched, "hs_err_pid78.log").writeText("# other process\n")
        val note = CrashReportFinder.collect(77, listOf(searched, File(searched, "missing")), appData)
        assertTrue(note!!.contains("ig9icd64.dll"))
        assertTrue(File(appData, "hs_err_pid77.log").isFile)
        assertNull(CrashReportFinder.collect(99, listOf(searched), appData))
    }

    @Test
    fun theWatchFlagIsRecognisedAndCarriesThePidAndTheOriginalArguments() {
        val parsed = GraphicsWatcher.parse(arrayOf("--graphics-watch", "1234", "a.txt", "--autostart"))
        assertEquals(1234L, parsed!!.first)
        assertEquals(listOf("a.txt", "--autostart"), parsed.second)
        assertNull(GraphicsWatcher.parse(arrayOf("a.txt")))
        assertNull(GraphicsWatcher.parse(arrayOf("--graphics-watch", "notanumber")))
    }

    @Test
    fun theWatcherReadsItsArgumentsFromTheUtf16CommandLineSoARelaunchKeepsFileNamesTheAnsiLauncherWouldMangle() {
        val source = (File("shared/src/desktopMain/kotlin/com/fileapex/platform/GraphicsWatcher.kt").takeIf { it.isFile }
            ?: File("src/desktopMain/kotlin/com/fileapex/platform/GraphicsWatcher.kt")).readText()
        val entry = source.substringAfter("fun runIfRequested").substringBefore("fun spawn")
        assertTrue(entry.contains("DesktopLaunchArguments.forThisProcess"))
    }
}
