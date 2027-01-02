package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Verifies Developer-ID-gated macOS upgrades (SMAppService background agent + Share Extension App Group IPC)
 * and confirms self-signed fallbacks remain intact.
 */
class MacDeveloperIdIntegrationsTest {
    @get:Rule val temp = TemporaryFolder()

    private class FakeSmAppService(
        var available: Boolean = true,
        var enabled: Boolean = false,
        var nextStatus: MacSmAppServiceResult = MacSmAppServiceResult.OK
    ) : MacSmAppServiceBridge {
        val calls = mutableListOf<Boolean>()
        override fun isAvailable(): Boolean = available
        override fun isEnabled(): Boolean = enabled
        override fun setEnabled(enable: Boolean): MacSmAppServiceResult {
            calls += enable
            if (nextStatus == MacSmAppServiceResult.OK) enabled = enable
            return nextStatus
        }
    }

    @Test fun installerUsesSmAppServiceWhenAvailableAndCleansLegacyPlist() {
        val home = temp.newFolder("home")
        val launchctlCalls = mutableListOf<List<String>>()
        val sm = FakeSmAppService(available = true, enabled = false)
        val installer = MacServiceInstaller(
            home = home,
            launcher = "/Applications/FileApex.app/Contents/MacOS/FileApex",
            uid = 501,
            run = { args -> launchctlCalls += args; 0 },
            smAppService = sm
        )
        // Seed a legacy LaunchAgent plist to verify cleanup on SMAppService enable.
        installer.plistFile.parentFile.mkdirs()
        installer.plistFile.writeText("legacy")

        val enable = installer.enable(startNow = true)
        assertTrue(enable.message, enable.ok)
        assertEquals(listOf(true), sm.calls)
        assertTrue(installer.isEnabled())
        assertFalse("legacy LaunchAgent plist should be removed when SMAppService takes over", installer.plistFile.exists())
        assertTrue("launchctl should not be called for SMAppService enable", launchctlCalls.isEmpty())

        val disable = installer.disable(stopNow = true)
        assertTrue(disable.message, disable.ok)
        assertEquals(listOf(true, false), sm.calls)
        assertFalse(installer.isEnabled())
    }

    @Test fun installerReportsApprovalNeededWhenSmAppServiceRequiresApproval() {
        val home = temp.newFolder("home")
        val sm = FakeSmAppService(available = true, enabled = false, nextStatus = MacSmAppServiceResult.REQUIRES_APPROVAL)
        val installer = MacServiceInstaller(
            home = home,
            launcher = "/Applications/FileApex.app/Contents/MacOS/FileApex",
            uid = 501,
            run = { 0 },
            smAppService = sm
        )

        val outcome = installer.enable(startNow = true)
        assertTrue(outcome.ok)
        assertTrue(outcome.message.contains("Login Items", ignoreCase = true))
    }

    @Test fun installerFallsBackToLaunchAgentWhenSmAppServiceUnavailable() {
        val home = temp.newFolder("home")
        val launchctlCalls = mutableListOf<List<String>>()
        val sm = FakeSmAppService(available = false)
        val installer = MacServiceInstaller(
            home = home,
            launcher = "/Applications/FileApex.app/Contents/MacOS/FileApex",
            uid = 501,
            run = { args -> launchctlCalls += args; 0 },
            smAppService = sm
        )

        val outcome = installer.enable(startNow = true)
        assertTrue(outcome.ok)
        assertTrue(installer.plistFile.isFile)
        assertTrue(sm.calls.isEmpty())
        assertEquals(1, launchctlCalls.size)
    }

    @Test fun smAppServiceSwiftAndGradleGatingMatch() {
        val swiftFile = File("../macos/Tray/MacSmAppService.swift")
        assertTrue("MacSmAppService.swift missing", swiftFile.isFile)
        val swift = swiftFile.readText()
        val trayBuild = File("../macos/scripts/build_tray_bridge.sh").readText()
        val nativeKt = File("../shared/src/desktopMain/kotlin/com/fileapex/platform/DesktopMacTrayNative.kt").readText()
        val buildGradle = File("../composeApp/build.gradle.kts").readText()

        for (symbol in listOf("fileapex_sm_service_is_available", "fileapex_sm_service_is_enabled", "fileapex_sm_service_set_enabled")) {
            assertTrue("Swift export missing: $symbol", swift.contains("@_cdecl(\"$symbol\")"))
            assertTrue("Kotlin JNA declaration missing: $symbol", nativeKt.contains("fun $symbol("))
        }
        assertTrue("build_tray_bridge.sh must compile MacSmAppService.swift", trayBuild.contains("MacSmAppService.swift"))
        assertTrue("build_tray_bridge.sh must link ServiceManagement", trayBuild.contains("-framework ServiceManagement"))
        assertTrue("composeApp/build.gradle.kts must gate embedded LaunchAgent on isMacDeveloperIdMode()", buildGradle.contains("embedMacServiceAgentPlistIn"))
    }

    @Test fun shareExtensionDeveloperIdEntitlementsUseAppGroupAndSelfSignedKeepsTemporaryException() {
        val shareDev = File("../macos/ShareExtension/ShareExtensionDeveloperId.entitlements")
        val bulletinDev = File("../macos/BulletinShareExtension/BulletinShareExtensionDeveloperId.entitlements")
        val shareSelf = File("../macos/ShareExtension/ShareExtension.entitlements")
        val bulletinSelf = File("../macos/BulletinShareExtension/BulletinShareExtension.entitlements")

        for (dev in listOf(shareDev, bulletinDev)) {
            assertTrue("missing ${dev.name}", dev.isFile)
            val text = dev.readText()
            assertTrue("${dev.name} must declare App Group", text.contains("com.apple.security.application-groups"))
            assertTrue("${dev.name} must include team group id", text.contains("75R57SAG7F.group.com.fileapex"))
            assertTrue("${dev.name} must allow read-only local-api.json lookup", text.contains("temporary-exception.files.home-relative-path.read-only"))
            assertFalse("${dev.name} must not ask for read-write temporary-exception", text.contains("temporary-exception.files.home-relative-path.read-write"))
        }
        for (self in listOf(shareSelf, bulletinSelf)) {
            assertTrue("${self.name} must retain temporary-exception for self-signed mode", self.readText().contains("temporary-exception"))
        }
    }

    @Test fun localApiFilePublishesToOptionalAppGroupMirror() {
        val dir = temp.newFolder("ipc")
        val primary = File(dir, "support/local-api.json")
        val mirror = File(dir, "group/local-api.json")
        val payload = """{"port":8080,"token":"abc"}"""

        LocalApiFile.publish(primary, payload, mirror = mirror)

        assertEquals(payload, primary.readText())
        assertEquals(payload, mirror.readText())
    }
}
