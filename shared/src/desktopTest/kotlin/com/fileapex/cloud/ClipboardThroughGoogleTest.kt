package com.fileapex.cloud

import com.fileapex.platform.PlatformFeatures
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clipboard may go through Google from an Android device or a computer; only Android gets something back. */
class ClipboardThroughGoogleTest {
    private fun source(path: String) = File("src/commonMain/kotlin/com/fileapex/$path").readText()

    @Test
    fun androidAndComputersMaySendAnIphoneMayNot() {
        listOf("Android", "Mac", "Windows", "Linux").forEach { assertTrue(it, PlatformFeatures.sendsClipboardThroughGoogle(it)) }
        assertFalse(PlatformFeatures.sendsClipboardThroughGoogle("iOS"))
    }

    @Test
    fun onlyAndroidReceivesGooglePushesSoOnlyItWaitsForAConfirmation() {
        assertTrue(PlatformFeatures.receivesGooglePushes("Android"))
        listOf("Mac", "Windows", "Linux", "iOS").forEach { assertFalse(it, PlatformFeatures.receivesGooglePushes(it)) }
        assertTrue(source("domain/clipboard/ClipboardShareCoordinator.kt").contains("receivesGooglePushes("))
        assertTrue(source("presentation/devices/DevicesClipboardActions.kt").contains("clipboard_sent_cloud_no_confirmation"))
    }

    @Test
    fun theSwitchIsShownWhereItWorks() {
        assertTrue(source("ui/settings/SettingsClipboardPage.kt").contains("sendsClipboardThroughGoogle("))
        assertTrue(source("ui/SettingsSubtitles.kt").contains("sendsClipboardThroughGoogle("))
    }

    @Test
    fun aMessageForADeviceWithoutAnAddressGoesToNobodyElse() {
        val targets = listOf(FcmWakeTarget("phone-a", "token-a"), FcmWakeTarget("phone-b", "token-b"))
        assertEquals("token-b", targets.of("phone-b")?.fcmToken)
        assertNull(targets.of("mac"))
        assertFalse(source("cloud/FcmWakeCoordinator.kt").contains(".firstOrNull()"))
    }
}
