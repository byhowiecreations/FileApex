package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the reversible Mac signing switch (FILEAPEX_MAC_SIGN_MODE=developer-id|self-signed) across
 * scripts/build-fileapex.sh, composeApp/build.gradle.kts, and macos/scripts/embed_extensions.sh.
 */
class MacSigningModeSwitchTest {
    private val buildGradle = File("../composeApp/build.gradle.kts").readText()
    private val buildScript = File("../scripts/build-fileapex.sh").readText()
    private val embedExtensions = File("../macos/scripts/embed_extensions.sh").readText()

    @Test fun buildScriptSupportsSelfSignedFlagAndExportsSignMode() {
        assertTrue("build-fileapex.sh must accept -self-signed", buildScript.contains("-self-signed"))
        assertTrue("build-fileapex.sh must export FILEAPEX_MAC_SIGN_MODE=self-signed", buildScript.contains("FILEAPEX_MAC_SIGN_MODE=self-signed"))
        assertTrue("usage must document -self-signed", buildScript.substringAfter("usage()").substringBefore("\n}\n").contains("-self-signed"))
    }

    @Test fun buildScriptRefusesNotarizationInSelfSignedMode() {
        val body = buildScript.substringAfter("notarize_mac()").substringBefore("\n)\n")
        assertTrue("notarize_mac must guard against self-signed mode", body.contains("FILEAPEX_MAC_SIGN_MODE") && body.contains("self-signed"))
    }

    @Test fun gradleDefinesMacSigningModeWithDeveloperIdDefaultAndSelfSignedFallback() {
        assertTrue("composeApp/build.gradle.kts must define macSigningMode()", buildGradle.contains("fun macSigningMode()"))
        val body = buildGradle.substringAfter("fun macSigningMode()").substringBefore("\n}\n")
        assertTrue(body.contains("FILEAPEX_MAC_SIGN_MODE"))
        assertTrue(body.contains("developer-id"))
        assertTrue(body.contains("self-signed"))
    }

    @Test fun signAndRequireDeveloperIdRespectSelfSignedMode() {
        val signBody = buildGradle.substringAfter("fun Project.signWithDeveloperId(").substringBefore("\n}\n")
        assertTrue("signWithDeveloperId must check macSigningMode()", signBody.contains("macSigningMode()") && signBody.contains("self-signed"))
        val requireBody = buildGradle.substringAfter("fun Project.requireDeveloperId(").substringBefore("\n}\n")
        assertTrue("requireDeveloperId must verify pinned local cert in self-signed mode", requireBody.contains("macSigningMode()") && requireBody.contains("pinnedSigningHash()"))
    }

    @Test fun embedExtensionsSelectsEntitlementsBySigningMode() {
        assertTrue("embed_extensions.sh must inspect FILEAPEX_MAC_SIGN_MODE", embedExtensions.contains("FILEAPEX_MAC_SIGN_MODE"))
        assertTrue("embed_extensions.sh must support self-signed entitlements fallback", embedExtensions.contains("self-signed"))
    }
}
