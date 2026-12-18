package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The macOS service is a per-user LaunchAgent in the signed-in user's own gui domain; it is never a system daemon. */
class MacServiceInstallerTest {
    @get:Rule val temp = TemporaryFolder()
    private val calls = mutableListOf<List<String>>()
    private val launcher = "/Applications/FileApex.app/Contents/MacOS/FileApex"

    private val home: File by lazy { temp.newFolder("home") }
    private val log get() = File(home, "Library/Logs/FileApex/service.log").path

    private fun installer(executable: String? = launcher, failing: Set<List<String>> = emptySet()) =
        MacServiceInstaller(home, executable, uid = 501) { args -> calls += args; if (args in failing) 1 else 0 }

    @Test fun thePlistIsExactlyThisAndNamesTheHeadlessFlag() {
        assertEquals(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
                <key>Label</key>
                <string>com.fileapex.service</string>
                <key>ProgramArguments</key>
                <array>
                    <string>/Applications/FileApex.app/Contents/MacOS/FileApex</string>
                    <string>--headless</string>
                </array>
                <key>RunAtLoad</key>
                <true/>
                <key>KeepAlive</key>
                <dict>
                    <key>SuccessfulExit</key>
                    <false/>
                </dict>
                <key>ProcessType</key>
                <string>Background</string>
                <key>LimitLoadToSessionType</key>
                <string>Aqua</string>
                <key>StandardOutPath</key>
                <string>/Users/test/Library/Logs/FileApex/service.log</string>
                <key>StandardErrorPath</key>
                <string>/Users/test/Library/Logs/FileApex/service.log</string>
            </dict>
            </plist>

            """.trimIndent(),
            MacServiceInstaller.plistText(launcher, "/Users/test/Library/Logs/FileApex/service.log")
        )
    }

    @Test fun aLauncherPathWithMarkupCharactersIsEscaped() {
        val text = MacServiceInstaller.plistText("/Users/a&b/<x>/FileApex", "/tmp/l.log")
        assertTrue(text.contains("<string>/Users/a&amp;b/&lt;x&gt;/FileApex</string>"))
    }

    @Test fun enableWritesThePlistAndLoadsItNow() {
        val installer = installer()

        val outcome = installer.enable()

        assertTrue(outcome.message, outcome.ok)
        assertEquals(MacServiceInstaller.plistText(launcher, log), installer.plistFile.readText())
        assertEquals(listOf(listOf("launchctl", "bootstrap", "gui/501", installer.plistFile.path)), calls)
        assertTrue(installer.isEnabled())
    }

    @Test fun enableForAWindowAppOnlyWritesTheEntrySoItStartsAtNextLogin() {
        val installer = installer()

        assertTrue(installer.enable(startNow = false).ok)

        assertTrue(installer.plistFile.isFile)
        assertTrue(calls.isEmpty())
    }

    @Test fun enableRefusesWhenTheLauncherIsUnknown() {
        val installer = installer(executable = null)

        assertFalse(installer.enable().ok)
        assertFalse(installer.plistFile.exists())
        assertTrue(calls.isEmpty())
    }

    @Test fun aBootstrapRefusalIsAnErrorUnlessTheServiceIsAlreadyLoaded() {
        val plist = File(home, "Library/LaunchAgents/com.fileapex.service.plist").path
        val bootstrap = listOf("launchctl", "bootstrap", "gui/501", plist)
        val print = listOf("launchctl", "print", "gui/501/com.fileapex.service")

        assertTrue(installer(failing = setOf(bootstrap)).enable().ok)
        assertTrue(calls.contains(print))
        assertFalse(installer(failing = setOf(bootstrap, print)).enable().ok)
    }

    @Test fun disableUnloadsAndRemovesTheEntry() {
        val installer = installer()
        installer.enable(startNow = false)
        calls.clear()

        val outcome = installer.disable()

        assertTrue(outcome.ok)
        assertEquals(listOf(listOf("launchctl", "bootout", "gui/501/com.fileapex.service")), calls)
        assertFalse(installer.plistFile.exists())
    }

    @Test fun disableForTheRunningWindowAppKeepsItRunning() {
        val installer = installer()
        installer.enable(startNow = false)
        calls.clear()

        assertTrue(installer.disable(stopNow = false).ok)

        assertTrue(calls.isEmpty())
        assertFalse(installer.plistFile.exists())
    }

    @Test fun disablingWhenNothingIsEnabledChangesNothing() {
        val installer = installer()

        assertTrue(installer.disable().ok)

        assertTrue(calls.isEmpty())
    }

    @Test fun refreshRewritesAStalePlistAndLeavesACurrentOrMissingOneAlone() {
        val installer = installer()
        installer.refresh()
        assertFalse(installer.plistFile.exists())
        installer.plistFile.parentFile.mkdirs()
        installer.plistFile.writeText("old")

        installer.refresh()
        assertEquals(MacServiceInstaller.plistText(launcher, log), installer.plistFile.readText())
        val stamp = installer.plistFile.lastModified()
        installer.refresh()
        assertEquals(stamp, installer.plistFile.lastModified())
    }

    @Test fun startAndLogCommandsGoThroughLaunchctlAndTheLogFile() {
        val installer = installer()
        assertNull(installer.managerStartCommand())
        installer.enable(startNow = false)

        assertEquals(listOf("launchctl", "kickstart", "gui/501/com.fileapex.service"), installer.managerStartCommand())
        assertEquals(log, installer.logFile.path)
    }
}
