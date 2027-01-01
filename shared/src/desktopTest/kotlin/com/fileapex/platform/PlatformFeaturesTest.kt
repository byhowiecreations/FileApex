package com.fileapex.platform

import com.fileapex.i18n.AppI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformFeaturesTest {
    @Test
    fun onlyDesktopsAndAndroidAnimateAnArrivingFile() {
        assertFalse(PlatformFeatures.animatesArrivals("iOS"))
        assertTrue(PlatformFeatures.animatesArrivals("Android"))
        assertTrue(PlatformFeatures.animatesArrivals("Mac"))
    }

    @Test
    fun dragGesturesAreOfferedEverywhereButTheiPhoneUntilItImplementsThem() {
        assertFalse(PlatformFeatures.dragGestures("iOS"))
        assertTrue(PlatformFeatures.dragGestures("Android"))
        assertTrue(PlatformFeatures.dragGestures("Mac"))
    }

    @Test
    fun theClipboardIsWatchedAutomaticallyOnlyWhereTheAppCanRunInTheBackground() {
        assertFalse(PlatformFeatures.watchesClipboardAutomatically("iOS"))
        assertTrue(PlatformFeatures.watchesClipboardAutomatically("Mac"))
        assertTrue(PlatformFeatures.watchesClipboardAutomatically("Windows"))
    }

    @Test
    fun onlyDesktopsAndAndroidReportGraphics() {
        assertFalse(PlatformFeatures.reportsGraphics("iOS"))
        assertTrue(PlatformFeatures.reportsGraphics("Android"))
        assertTrue(PlatformFeatures.reportsGraphics("Mac"))
    }

    @Test
    fun theAdvancedSettingsTextNamesRemoteAccessOnlyWhereItExists() {
        assertEquals("settings_show_advanced_desc_ios", PlatformFeatures.advancedSettingsTextKey("iOS"))
        assertEquals("settings_show_advanced_desc", PlatformFeatures.advancedSettingsTextKey("Android"))
        assertEquals("settings_show_advanced_desc", PlatformFeatures.advancedSettingsTextKey("macOS"))
    }

    /** The F-Droid build is compiled without Tailscale, Iroh and Google, so nothing may promise them there. */
    @Test
    fun theFdroidBuildPromisesNoRemoteAccess() {
        assertFalse(PlatformFeatures.remoteAccess("Android", fdroidBuild = true))
        assertFalse(PlatformFeatures.remoteAccess("iOS", fdroidBuild = false))
        assertTrue(PlatformFeatures.remoteAccess("Android", fdroidBuild = false))
        assertTrue(PlatformFeatures.remoteAccess("macOS", fdroidBuild = false))
        val text = AppI18n.t(PlatformFeatures.advancedSettingsTextKey("Android", fdroidBuild = true))
        for (absent in listOf("Tailscale", "Iroh", "Drive", "backup")) assertFalse("$absent in: $text", absent in text)
    }

    /** A store build never asks GitHub for updates and has no setting for it. */
    @Test
    fun theSetupCardSpeaksOfUpdateChecksOnlyInABuildThatMakesThem() {
        assertTrue("GitHub" in AppI18n.t(PlatformFeatures.setupCardTextKey(updatedByStore = false)))
        val store = AppI18n.t(PlatformFeatures.setupCardTextKey(updatedByStore = true))
        assertFalse(store, "GitHub" in store || "update" in store)
    }

    @Test
    fun onlyTheIphoneHasNoQuitRow() {
        assertFalse(PlatformFeatures.quitsFromSettings("iOS"))
        assertTrue(PlatformFeatures.quitsFromSettings("Android"))
        assertTrue(PlatformFeatures.quitsFromSettings("macOS"))
    }

    @Test
    fun onlyTheIphoneKeepsStorageAndUptimeToItself() {
        assertFalse(PlatformFeatures.reportsStorageAndUptime("iOS"))
        assertTrue(PlatformFeatures.reportsStorageAndUptime("Android"))
        assertTrue(PlatformFeatures.reportsStorageAndUptime("macOS"))
        assertTrue(PlatformFeatures.reportsStorageAndUptime(""))
    }

    @Test
    fun theIphoneHasNoPlacesOfItsOwnToManage() {
        assertFalse(PlatformFeatures.managesLocalPlaces("iOS"))
        assertTrue(PlatformFeatures.managesLocalPlaces("Android"))
        assertTrue(PlatformFeatures.managesLocalPlaces("macOS"))
    }

    @Test
    fun onlyTheIphoneLeavesUnknownBonjourIdsAlone() {
        assertFalse(PlatformFeatures.probesUnknownBonjourIds("iOS"))
        assertTrue(PlatformFeatures.probesUnknownBonjourIds("Android"))
        assertTrue(PlatformFeatures.probesUnknownBonjourIds("macOS"))
    }

    @Test
    fun theIphoneReceivesIntoItsOneFolderAndOffersNoChoice() {
        assertFalse(PlatformFeatures.choosesReceiveFolder("iOS"))
        assertTrue(PlatformFeatures.choosesReceiveFolder("Android"))
        assertTrue(PlatformFeatures.choosesReceiveFolder("macOS"))
    }

    @Test
    fun theIphoneNamesTheSharedDrivesPageForItsLocations() {
        assertEquals("shared_iphone_locations", PlatformFeatures.sharedDrivesTitleKey("iOS"))
        assertEquals("shared_drives", PlatformFeatures.sharedDrivesTitleKey("macOS"))
    }

    @Test
    fun onlyTheIphoneOffersSavingMediaToPhotos() {
        assertTrue(PlatformFeatures.savesReceivedMediaToPhotos("iOS"))
        assertFalse(PlatformFeatures.savesReceivedMediaToPhotos("Android"))
    }

    @Test
    fun onlyTheIphoneNamesItsSandboxRoot() {
        assertEquals("FileApex", PlatformFeatures.sandboxRootLabel("iOS"))
        assertNull(PlatformFeatures.sandboxRootLabel("Android"))
        assertNull(PlatformFeatures.sandboxRootLabel("macOS"))
    }

    @Test
    fun theSharedLocationsPageNamesTheDeviceItIsOn() {
        assertEquals("iPad", PlatformFeatures.appleDeviceName("iPad14,8"))
        assertEquals("iPhone", PlatformFeatures.appleDeviceName("iPhone18,1"))
    }

    /** Files dragged in from other apps are taken on the desktop home page only; the iPhone and iPad take none yet. */
    @Test
    fun onlyTheDesktopHomePageInvitesDroppedFiles() {
        for (desktop in listOf("macOS", "Windows", "Linux")) assertTrue(PlatformFeatures.homeTakesDroppedFiles(desktop))
        for (other in listOf("iOS", "Android")) assertFalse(PlatformFeatures.homeTakesDroppedFiles(other))
    }

    @Test
    fun theIphoneSaysWhatItsLiveActivityReallyDoes() {
        assertEquals("live_activity_desc_ios", PlatformFeatures.liveActivityTextKey("iOS"))
        assertEquals("live_activity_desc", PlatformFeatures.liveActivityTextKey("Android"))
    }

    @Test
    fun androidOpensThePageForItsReceiveFolderOnly() {
        assertEquals("receive_folder", PlatformFeatures.sharedDrivesTitleKey("Android"))
        assertFalse(PlatformFeatures.offersSharingOtherDrives("Android"))
        assertTrue(PlatformFeatures.savesReceivedMediaToDcim("Android"))
        for (other in listOf("iOS", "macOS", "Windows", "Linux")) {
            assertTrue(PlatformFeatures.offersSharingOtherDrives(other))
            assertFalse(PlatformFeatures.savesReceivedMediaToDcim(other))
        }
    }

    @Test
    fun theSharedLocationsTextSpeaksOfDrivesOnlyWhereThereAreDrives() {
        assertEquals("shared_iphone_locations_switch", PlatformFeatures.sharedDrivesSwitchKey("iOS"))
        assertEquals("shared_iphone_locations_desc", PlatformFeatures.sharedDrivesDescKey("iOS"))
        assertEquals("shared_drives_switch", PlatformFeatures.sharedDrivesSwitchKey("Mac"))
        assertEquals("shared_drives_desc", PlatformFeatures.sharedDrivesDescKey("Mac"))
    }

    /** The Mac's text names macOS and its System Settings, which an iPhone does not have. */
    @Test
    fun theNotificationsOffTextNamesTheRightSettings() {
        assertEquals("iphone_notifications_off_title" to "iphone_notifications_off_desc", PlatformFeatures.notificationsOffTextKeys("iOS"))
        assertEquals("system_notifications_off_title" to "system_notifications_off_desc", PlatformFeatures.notificationsOffTextKeys("macOS"))
    }
}
