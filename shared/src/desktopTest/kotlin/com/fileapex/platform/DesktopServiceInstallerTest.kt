package com.fileapex.platform

import com.fileapex.security.tls.LinuxTlsVault
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** `fileapex service enable` and `disable`: exact unit text, idempotent, temp directories only, never over a keyring-sealed key. */
class DesktopServiceInstallerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val calls = mutableListOf<List<String>>()
    private var failing: List<String>? = null

    private fun installer(
        executable: String? = "/opt/fileapex/bin/FileApex",
        systemd: Boolean = true,
        configHome: File = temp.newFolder("config"),
        appData: File = temp.newFolder("data")
    ) = DesktopServiceInstaller(configHome, appData, executable, { systemd }) { args -> calls += args; if (args == failing) 1 else 0 }

    private fun unitFile(installer: DesktopServiceInstaller) = installer.unitFile
    private fun sealedHeader(dir: File, name: String, scheme: Int, kind: Byte) {
        File(dir, "tls").apply { mkdirs() }.resolve(name).writeBytes(byteArrayOf(scheme.toByte(), kind, 9, 9))
    }

    @Test
    fun theUnitTextIsExactlyThisAndNamesTheHeadlessFlag() {
        assertEquals(
            """
            [Unit]
            Description=FileApex background service
            After=network-online.target
            Wants=network-online.target

            [Service]
            Type=notify
            NotifyAccess=all
            TimeoutStartSec=120
            ExecStart="/opt/fileapex/bin/FileApex" --headless
            Restart=on-failure
            RestartSec=5
            RestartPreventExitStatus=2 3
            TimeoutStopSec=15
            KillMode=mixed
            SuccessExitStatus=143

            [Install]
            WantedBy=default.target

            """.trimIndent(),
            DesktopServiceInstaller.unitText("/opt/fileapex/bin/FileApex")
        )
    }

    @Test
    fun aLauncherPathWithSpacesQuotesAndPercentSignsIsQuotedForSystemd() {
        val text = DesktopServiceInstaller.unitText("/home/a b/\"x\"/Fil%eApex")

        assertTrue(text, text.contains("ExecStart=\"/home/a b/\\\"x\\\"/Fil%%eApex\" --headless"))
    }

    @Test
    fun enableWritesTheUnitReloadsAndEnablesItNow() {
        val installer = installer()

        val outcome = installer.enable()

        assertTrue(outcome.message, outcome.ok)
        assertEquals(DesktopServiceInstaller.unitText("/opt/fileapex/bin/FileApex"), unitFile(installer).readText())
        assertEquals(
            listOf(listOf("systemctl", "--user", "daemon-reload"), listOf("systemctl", "--user", "enable", "--now", "fileapex.service")),
            calls
        )
    }

    @Test
    fun refreshRewritesAnInstalledUnitFromAnOlderVersionAndReloads() {
        val installer = installer()
        installer.unitFile.parentFile.mkdirs()
        installer.unitFile.writeText("[Service]\nType=simple\n")

        installer.refresh()

        assertEquals(DesktopServiceInstaller.unitText("/opt/fileapex/bin/FileApex"), installer.unitFile.readText())
        assertEquals(listOf(listOf("systemctl", "--user", "daemon-reload")), calls)
    }

    @Test
    fun refreshLeavesACurrentUnitAndAMissingUnitAlone() {
        val installer = installer()
        installer.refresh()
        assertFalse(installer.unitFile.exists())
        installer.enable(startNow = false)
        calls.clear()

        installer.refresh()

        assertTrue(calls.isEmpty())
    }

    @Test
    fun enableTwiceLeavesOneIdenticalUnit() {
        val installer = installer()
        installer.enable()
        val first = unitFile(installer).readText()

        assertTrue(installer.enable().ok)

        assertEquals(first, unitFile(installer).readText())
    }

    @Test
    fun enableRefusesWhenTheLauncherIsUnknown() {
        val installer = installer(executable = null)

        val outcome = installer.enable()

        assertFalse(outcome.ok)
        assertFalse(unitFile(installer).exists())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun enableRefusesWhileTheTlsIdentityOrSigningKeyIsStillSealedWithTheKeyring() {
        val data = temp.newFolder("keyring-data")
        sealedHeader(data, "signing_key.v1", LinuxTlsVault.SCHEME, LinuxTlsVault.KIND_KEYRING)
        val installer = installer(appData = data)

        val outcome = installer.enable()

        assertFalse(outcome.ok)
        assertTrue(outcome.message, outcome.message.contains("Open FileApex"))
        assertFalse(unitFile(installer).exists())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun keysWrappedWithTheKeyFileDoNotBlockEnable() {
        val data = temp.newFolder("file-data")
        sealedHeader(data, "tls_identity.v1", LinuxTlsVault.SCHEME, LinuxTlsVault.KIND_FILE)
        sealedHeader(data, "signing_key.v1", LinuxTlsVault.SCHEME, LinuxTlsVault.KIND_FILE)

        assertTrue(installer(appData = data).enable().ok)
    }

    @Test
    fun aFailingSystemctlIsReportedAndNotCalledSuccess() {
        failing = listOf("systemctl", "--user", "enable", "--now", "fileapex.service")

        val outcome = installer().enable()

        assertFalse(outcome.ok)
        assertTrue(outcome.message, outcome.message.contains("systemctl"))
    }

    @Test
    fun disableStopsDisablesRemovesTheUnitAndReloads() {
        val installer = installer()
        installer.enable()
        calls.clear()

        val outcome = installer.disable()

        assertTrue(outcome.message, outcome.ok)
        assertFalse(unitFile(installer).exists())
        assertEquals(
            listOf(listOf("systemctl", "--user", "disable", "--now", "fileapex.service"), listOf("systemctl", "--user", "daemon-reload")),
            calls
        )
    }

    @Test
    fun disableWhenNothingWasEnabledSucceedsAndTouchesNothing() {
        val installer = installer()

        val outcome = installer.disable()

        assertTrue(outcome.ok)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun withoutSystemdEnableWritesAnAutostartEntryWithTheHeadlessFlag() {
        val config = temp.newFolder("nosystemd-config")
        val installer = installer(systemd = false, configHome = config)

        val outcome = installer.enable()

        assertTrue(outcome.message, outcome.ok)
        val entry = File(config, "autostart/fileapex-service.desktop")
        assertTrue(entry.readText().contains("Exec=\"/opt/fileapex/bin/FileApex\" --headless"))
        assertTrue(entry.readText().contains("NoDisplay=true"))
        assertTrue(calls.isEmpty())
        assertNull(installer.unitFile.takeIf { it.exists() })

        assertTrue(installer.disable().ok)
        assertFalse(entry.exists())
    }

    @Test
    fun theLauncherIsTheAppImageWhenRunFromOneThenThePackagedLauncher() {
        assertEquals("/x/FileApex.AppImage", DesktopServiceInstaller.resolveLauncher({ if (it == "APPIMAGE") "/x/FileApex.AppImage" else null }, { "/opt/fileapex/bin/FileApex" }))
        assertEquals("/opt/fileapex/bin/FileApex", DesktopServiceInstaller.resolveLauncher({ null }, { if (it == "jpackage.app-path") "/opt/fileapex/bin/FileApex" else null }))
        assertNull(DesktopServiceInstaller.resolveLauncher({ null }, { null }))
    }

    @Test
    fun enablingWithoutStartingLeavesTheRunningWindowAppAloneAndTheStateReadsEnabled() {
        val installer = installer()
        assertFalse(installer.isEnabled())
        assertTrue(installer.enable(startNow = false).ok)
        assertEquals(
            listOf(listOf("systemctl", "--user", "daemon-reload"), listOf("systemctl", "--user", "enable", "fileapex.service")),
            calls
        )
        assertTrue(installer.isEnabled())
        assertTrue(installer.disable().ok)
        assertFalse(installer.isEnabled())
    }

    @Test
    fun withoutSystemdTheAutostartEntryIsTheEnabledState() {
        val installer = installer(systemd = false)
        assertFalse(installer.isEnabled())
        assertTrue(installer.enable(startNow = false).ok)
        assertTrue(installer.isEnabled())
        assertTrue(installer.disable().ok)
        assertFalse(installer.isEnabled())
    }
}
