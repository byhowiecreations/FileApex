package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What Apple checks on a signed iPhone build: entitlements that follow the profile (iosApp/write-entitlements.sh) and the bundles' declarations. */
class IosEntitlementsScriptTest {
    private val script = File("../iosApp/write-entitlements.sh").absolutePath

    private fun entitlements(profileEntitlements: String, call: String): String {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val dir = Files.createTempDirectory("fileapex-entitlements").toFile()
        try {
            val profile = File(dir, "profile.plist")
            profile.writeText("<plist version=\"1.0\"><dict><key>Entitlements</key><dict>$profileEntitlements</dict></dict></plist>")
            val out = File(dir, "out.entitlements")
            val process = ProcessBuilder(
                "bash", "-c", "set -euo pipefail; source '$script'; write_entitlements '${out.path}' '${profile.path}' TEAM123456 $call; plutil -convert json -o - '${out.path}'"
            ).redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().readText()
            assertTrue("timed out", process.waitFor(30, TimeUnit.SECONDS))
            assertEquals(text, 0, process.exitValue())
            return text.replace("\\/", "/")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aStoreProfileGivesTestFlightItsEntitlementAndNoDebugger() {
        val text = entitlements("<key>get-task-allow</key><false/><key>beta-reports-active</key><true/>", "com.fileapex.ios")
        assertTrue(text, text.contains("\"beta-reports-active\":true"))
        assertTrue(text, text.contains("\"get-task-allow\":false"))
    }

    @Test fun aDevelopmentProfileKeepsTheDebuggerAndNeverClaimsTestFlight() {
        val text = entitlements("<key>get-task-allow</key><true/>", "com.fileapex.ios")
        assertFalse(text, text.contains("beta-reports-active"))
        assertTrue(text, text.contains("\"get-task-allow\":true"))
    }

    /** Apple gives no push address to a build whose entitlement is missing or differs from its profile. */
    @Test fun notificationsThroughAppleFollowTheProfile() {
        for (environment in listOf("development", "production")) {
            val text = entitlements("<key>get-task-allow</key><true/><key>aps-environment</key><string>$environment</string>", "com.fileapex.ios")
            assertTrue(text, text.contains("\"aps-environment\":\"$environment\""))
        }
        val without = entitlements("<key>get-task-allow</key><true/>", "com.fileapex.ios")
        assertFalse(without, without.contains("aps-environment"))
    }

    /** The relay sends only the names of these texts, so a missing one would show nothing to the owner. */
    @Test fun theFileWaitingTextsAreInTheAppInEveryLanguage() {
        val relay = File("../docs/website-worker/functions/_lib/apns.js").takeIf { it.exists() }?.readText()
        for (language in listOf("en", "es", "zh-Hans")) {
            val texts = File("../iosApp/host/$language.lproj/Localizable.strings").readText()
            for (key in listOf("PUSH_FILE_WAITING_TITLE", "PUSH_FILE_WAITING_BODY")) {
                assertTrue("$language $key", Regex("\"$key\" = \"[^\"]+\";").containsMatchIn(texts))
                if (relay != null) assertTrue(key, relay.contains("'$key'"))
            }
            assertTrue(language, texts.substringAfter("PUSH_FILE_WAITING_TITLE").substringBefore(";").contains("%@"))
        }
        for (script in listOf("build-device-app.sh", "build-simulator-app.sh")) {
            assertTrue(script, File("../iosApp/$script").readText().contains("cp -R \"\$ROOT/iosApp/host/\"*.lproj \"\$OUT/\""))
        }
        assertTrue(File("../iosApp/host/Info.plist").readText().contains("<key>CFBundleDevelopmentRegion</key><string>en</string>"))
    }

    /** Apple's tool lists a real iPhone by a long or by a short id, depending on its version. */
    @Test fun theInstallFindsARealIphoneByEitherKindOfId() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val filter = File("../iosApp/build-device-app.sh").readText().substringAfter("devicectl list devices 2>/dev/null | awk '").substringBefore("')\"")
        val simulated = "iPhone 17   C0E03FDC-0799-4F90-8F4B-5B48F5766C49 (UDID)   connected   iPhone 17 (iPhone18,3)   simulated"
        for (id in listOf("00001234-0001234567890ABC", "A1B2C3D4-0799-4F90-8F4B-5B48F5766C49")) {
            val process = ProcessBuilder("awk", filter).redirectErrorStream(true).start()
            process.outputStream.use { it.write("$simulated\nMy phone   $id (UDID)   available (paired)   iPhone 17 Pro (iPhone18,1)   physical\n".toByteArray()) }
            assertEquals(id, process.inputStream.bufferedReader().readText().trim())
        }
    }

    @Test fun theShareSheetReadsTheAppsKeysAndBothShareTheGroup() {
        val text = entitlements("<key>get-task-allow</key><true/>", "com.fileapex.ios.share com.fileapex.ios")
        assertTrue(text, text.contains("\"application-identifier\":\"TEAM123456.com.fileapex.ios.share\""))
        assertTrue(text, text.contains("[\"TEAM123456.com.fileapex.ios.share\",\"TEAM123456.com.fileapex.ios\"]"))
        assertTrue(text, text.contains("[\"group.com.fileapex.ios\"]"))
    }

    /** App Store Connect refuses an upload (90502) in which any bundle with arm64 code leaves this out. */
    @Test fun theAppAndTheShareSheetBothDeclareArm64() {
        for (bundle in listOf("host", "share")) {
            val plist = File("../iosApp/$bundle/Info.plist").readText()
            val declared = Regex("<key>UIRequiredDeviceCapabilities</key>\\s*<array>(.*?)</array>", RegexOption.DOT_MATCHES_ALL).find(plist)
            assertTrue(bundle, declared != null && declared.groupValues[1].contains("<string>arm64</string>"))
        }
    }

    /** Apple takes no upload below iOS 15 from April 2027 (ITMS-90068), and a part linked for another version would warn or fail at launch. */
    @Test fun everyPartOfTheIphoneAppIsBuiltForIos15() {
        val minimum = Regex("osVersionMin\\.ios_\\w+=([0-9.]+)|arm64-apple-ios([0-9.]+)|--minimum-deployment-target ([0-9.]+)|<key>MinimumOSVersion</key><string>([0-9.]+)<|IPHONEOS_DEPLOYMENT_TARGET = ([0-9.]+)")
        val files = listOf(
            "shared/build.gradle.kts", "composeApp/build.gradle.kts", "iosApp/build.gradle.kts", "iosApp/build-device-app.sh",
            "iosApp/build-simulator-app.sh", "iosApp/host/Info.plist", "iosApp/share/Info.plist", "iosApp/signing/HelperProj.xcodeproj/project.pbxproj"
        )
        for (file in files) {
            val found = minimum.findAll(File("../$file").readText()).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() }.trimEnd('.') }.toSet()
            assertEquals(file, setOf("15.0"), found)
        }
    }
}
