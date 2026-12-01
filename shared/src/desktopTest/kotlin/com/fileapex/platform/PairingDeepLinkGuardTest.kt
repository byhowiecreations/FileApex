package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A pairing link must never start pairing from outside the app. Any web page or app can fire a browsable link, and a
 * paired device gets the same access as its owner, so pairing starts only from the app's own scanner or menus.
 */
class PairingDeepLinkGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.exists() } ?: File("..").resolve(path)

    private val manifests = listOf(
        "composeApp/src/androidMain/AndroidManifest.xml",
        "composeApp/src/github/AndroidManifest.xml",
        "composeApp/src/fdroid/AndroidManifest.xml"
    )

    @Test
    fun noManifestRegistersAPairLink() {
        val offenders = manifests.map(::repoFile).filter { it.isFile }
            .filter { Regex("""android:host\s*=\s*"pair"""").containsMatchIn(it.readText()) }
            .map { it.path }
        assertEquals("a manifest still opens the app from a pair link: $offenders", emptyList<String>(), offenders)
    }

    @Test
    fun noPairLinkSchemeSitsNextToABrowsableFilter() {
        val offenders = manifests.map(::repoFile).filter { it.isFile }.flatMap { file ->
            Regex("""<intent-filter>.*?</intent-filter>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText())
                .map { it.value }
                .filter { "BROWSABLE" in it && Regex("""android:host\s*=\s*"(pair|omninode)"""").containsMatchIn(it) }
                .map { file.path }
                .toList()
        }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun theActivityDoesNotTurnAnIncomingLinkIntoAPairingPayload() {
        val source = repoFile("composeApp/src/androidMain/kotlin/com/fileapex/MainActivity.kt").readText()
        assertFalse("MainActivity parses a pairing payload from an intent", source.contains("PairingPayload"))
        assertFalse(source.contains("pairingTextFromDeepLink"))
    }

    @Test
    fun theInAppScannerStillPairs() {
        val actions = repoFile("shared/src/commonMain/kotlin/com/fileapex/presentation/devices/DevicesPairingActions.kt").readText()
        assertTrue(actions.contains("fun pairFromQrPayload"))
    }
}
