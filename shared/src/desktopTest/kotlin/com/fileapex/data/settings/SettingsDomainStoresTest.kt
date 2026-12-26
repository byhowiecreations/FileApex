package com.fileapex.data.settings

import com.fileapex.domain.clipboard.ClipboardShareMode
import com.fileapex.domain.diagnostics.DeviceDetailsDisplayPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each settings domain is reached through its own store; a value set there survives a restart and `resetToDefaults` clears it. */
class SettingsDomainStoresTest {
    private class MemoryKvStore : SettingsKvStore {
        private val data = mutableMapOf<String, Any>()
        override fun contains(key: String): Boolean = key in data
        override fun getBoolean(key: String, default: Boolean): Boolean = (data[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getString(key: String, default: String): String = (data[key] as? String) ?: default
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getInt(key: String, default: Int): Int = (data[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { data[key] = value }
        override fun getLong(key: String, default: Long): Long = (data[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun keys(prefix: String): List<String> = data.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() { data.clear() }
    }

    @Test
    fun googleAccountKeepsItsEmailAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.googleAccount.setEmail("a@example.org")
        assertEquals("a@example.org", BaseAppSettings(kv).googleAccount.email.value)
        settings.resetToDefaults()
        assertEquals("", settings.googleAccount.email.value)
    }

    @Test
    fun clipboardKeepsItsShareModeAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val other = ClipboardShareMode.entries.first { it != settings.clipboard.shareMode.value }
        settings.clipboard.setShareMode(other)
        assertEquals(other, BaseAppSettings(kv).clipboard.shareMode.value)
        settings.resetToDefaults()
        assertTrue(settings.clipboard.shareMode.value != other)
    }

    @Test
    fun notificationsKeepTheirSwitchesAndLoseThemOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val before = settings.notifications.fileTransferEnabled.value
        settings.notifications.setFileTransferEnabled(!before)
        assertEquals(!before, BaseAppSettings(kv).notifications.fileTransferEnabled.value)
        settings.resetToDefaults()
        assertEquals(before, settings.notifications.fileTransferEnabled.value)
    }

    @Test
    fun dropFilesKeepsItsDragModeAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.dropFiles.setDragMode(DropFilesDragMode.OnShake)
        assertEquals(DropFilesDragMode.OnShake, BaseAppSettings(kv).dropFiles.dragMode.value)
        settings.resetToDefaults()
        assertEquals(DropFilesDragMode.Off, settings.dropFiles.dragMode.value)
    }

    @Test
    fun dockIconKeepsItsSwitchAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val before = settings.dockIcon.enabled.value
        settings.dockIcon.setEnabled(!before)
        assertEquals(!before, BaseAppSettings(kv).dockIcon.enabled.value)
        settings.resetToDefaults()
        assertEquals(before, settings.dockIcon.enabled.value)
    }

    @Test
    fun updateCheckKeepsItsSwitchAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val before = settings.updateCheck.enabled.value
        settings.updateCheck.setEnabled(!before)
        assertEquals(!before, BaseAppSettings(kv).updateCheck.enabled.value)
        settings.resetToDefaults()
        assertEquals(before, settings.updateCheck.enabled.value)
    }

    @Test
    fun bulletinKeepsItsSeenTimeAndCursors() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.bulletin.setSeenAt(42L)
        settings.bulletin.setDeltaCursor("dev", 7L)
        assertEquals(42L, BaseAppSettings(kv).bulletin.seenAtEpochMs.value)
        assertTrue(BaseAppSettings(kv).bulletin.hasBackfilled())
        settings.bulletin.clearDeltaCursors()
        assertFalse(BaseAppSettings(kv).bulletin.hasBackfilled())
    }

    @Test
    fun explorerFavoritesAreKeptAndClearedOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.explorerFavoritesStore.toggle("/a/b")
        assertEquals(listOf("/a/b"), BaseAppSettings(kv).explorerFavoritesStore.favorites.value)
        settings.resetToDefaults()
        assertTrue(settings.explorerFavoritesStore.favorites.value.isEmpty())
    }

    @Test
    fun irohRelayKeepsItsAddress() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.irohRelay.save(true, "https://relay.example.org", "token")
        assertEquals("https://relay.example.org", BaseAppSettings(kv).irohRelay.url.value)
    }

    @Test
    fun pinKeepsItsValuesCleansTheCodeAndLosesThemOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.pin.setRequiredEnabled(true)
        settings.pin.setDevicePin("12ab34567890")
        settings.pin.setLockoutEnabled(true)
        settings.pin.setIdleTimeout(PinIdleTimeout.entries.first { it != PinIdleTimeout.DEFAULT })
        val restarted = BaseAppSettings(kv).pin
        assertTrue(restarted.requiredEnabled.value)
        assertEquals("12345678", restarted.devicePin.value)
        assertTrue(restarted.lockoutEnabled.value)
        assertTrue(restarted.idleTimeout.value != PinIdleTimeout.DEFAULT)
        settings.resetToDefaults()
        assertFalse(settings.pin.requiredEnabled.value)
        assertEquals("", settings.pin.devicePin.value)
        assertEquals(PinIdleTimeout.DEFAULT, settings.pin.idleTimeout.value)
    }

    @Test
    fun explorerKeepsItsViewChoicesAndLosesThemOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.explorer.setShowHidden(true)
        settings.explorer.setViewMode(ExplorerViewMode.Grid)
        settings.explorer.setSplitFraction(0.5f, persist = true)
        val restarted = BaseAppSettings(kv).explorer
        assertTrue(restarted.showHidden.value)
        assertEquals(ExplorerViewMode.Grid, restarted.viewMode.value)
        assertEquals(0.5f, restarted.splitFraction.value, 0.001f)
        settings.resetToDefaults()
        assertFalse(settings.explorer.showHidden.value)
        assertEquals(ExplorerViewMode.List, settings.explorer.viewMode.value)
        assertEquals(0.38f, settings.explorer.splitFraction.value, 0.001f)
    }

    @Test
    fun desktopKeepsItsLayoutAndLosesItOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val other = DesktopLayoutMode.entries.first { it != DesktopLayoutMode.DEFAULT }
        settings.desktop.setLayoutMode(other)
        settings.desktop.setSplitFraction(0.5f, persist = true)
        assertEquals(other, BaseAppSettings(kv).desktop.layoutMode.value)
        assertEquals(0.5f, BaseAppSettings(kv).desktop.splitFraction.value, 0.001f)
        settings.resetToDefaults()
        assertEquals(DesktopLayoutMode.DEFAULT, settings.desktop.layoutMode.value)
        assertEquals(0.35f, settings.desktop.splitFraction.value, 0.001f)
    }

    @Test
    fun kineticKeepsItsStyleAndTheCleanModeTogglesTheOthers() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.kinetic.setSphereCleanMode(true)
        assertFalse(settings.kinetic.sphereConnectedLinesEnabled.value)
        assertFalse(settings.kinetic.sphereOrbitalRingsEnabled.value)
        assertTrue(BaseAppSettings(kv).kinetic.sphereCleanMode.value)
        settings.kinetic.setNodeOffset("dev", 1f, 2f, persist = true)
        assertEquals(1f to 2f, BaseAppSettings(kv).kinetic.nodeOffsets.value["dev"])
        settings.resetToDefaults()
        assertFalse(settings.kinetic.sphereCleanMode.value)
        assertTrue(settings.kinetic.sphereConnectedLinesEnabled.value)
        assertTrue(settings.kinetic.nodeOffsets.value.isEmpty())
    }

    @Test
    fun cellularAndDriveRelayKeepTheirSwitchesAndLoseThemOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.cellular.setEnabled(true)
        settings.driveRelay.setEnabled(true)
        settings.driveRelay.setPurgeAfter72Hours(false)
        assertTrue(BaseAppSettings(kv).cellular.enabled.value)
        assertTrue(BaseAppSettings(kv).driveRelay.enabled.value)
        assertFalse(BaseAppSettings(kv).driveRelay.purgeAfter72Hours.value)
        settings.resetToDefaults()
        assertFalse(settings.cellular.enabled.value)
        assertFalse(settings.driveRelay.enabled.value)
        assertTrue(settings.driveRelay.purgeAfter72Hours.value)
    }

    @Test
    fun tailscaleAndIrohSwitchesAreKeptAndLostOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.tailscale.setEnabled(true)
        settings.tailscale.setAuthKey("tskey")
        settings.irohSwitches.setEnabled(true)
        settings.irohSwitches.setRestWhenIdle(false)
        assertTrue(BaseAppSettings(kv).tailscale.enabled.value)
        assertEquals("tskey", BaseAppSettings(kv).tailscale.authKey.value)
        assertTrue(BaseAppSettings(kv).irohSwitches.enabled.value)
        assertFalse(BaseAppSettings(kv).irohSwitches.restWhenIdle.value)
        settings.resetToDefaults()
        assertFalse(settings.tailscale.enabled.value)
        assertEquals("", settings.tailscale.authKey.value)
        assertFalse(settings.irohSwitches.enabled.value)
        assertTrue(settings.irohSwitches.restWhenIdle.value)
    }

    @Test
    fun clusterCountersAreKeptAndLostOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.cluster.setMembershipVersion(9L)
        settings.cluster.setDeviceOrderIds("a,b")
        settings.cluster.lanScanBackoffState = "x"
        assertEquals(9L, BaseAppSettings(kv).cluster.membershipVersion.value)
        assertEquals("a,b", BaseAppSettings(kv).cluster.deviceOrderIds.value)
        assertEquals("x", BaseAppSettings(kv).cluster.lanScanBackoffState)
        settings.resetToDefaults()
        assertEquals(0L, settings.cluster.membershipVersion.value)
        assertEquals("", settings.cluster.deviceOrderIds.value)
        assertEquals("", settings.cluster.lanScanBackoffState)
    }

    @Test
    fun appearanceKeepsThemeLanguageAndBoardStyleAndLosesThemOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val theme = AppTheme.entries.first { it != AppTheme.DEFAULT }
        val board = BulletinBoardStyle.entries.first { it != BulletinBoardStyle.DEFAULT }
        settings.appearance.setTheme(theme)
        settings.appearance.setLanguage("es")
        settings.appearance.setBulletinBoardStyle(board)
        settings.appearance.setCarouselFavoriteDevice("dev-1")
        val restarted = BaseAppSettings(kv).appearance
        assertEquals(theme, restarted.theme.value)
        assertEquals("es", restarted.language.value)
        assertEquals(board, restarted.bulletinBoardStyle.value)
        assertEquals("dev-1", restarted.carouselFavoriteDevice.value)
        settings.resetToDefaults()
        assertEquals(AppTheme.DEFAULT, settings.appearance.theme.value)
        assertEquals("", settings.appearance.language.value)
        assertEquals(BulletinBoardStyle.DEFAULT, settings.appearance.bulletinBoardStyle.value)
        assertEquals("", settings.appearance.carouselFavoriteDevice.value)
    }

    @Test
    fun onboardingFlagsResetButTheWelcomeTutorialIsKept() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.onboarding.setWelcomeTutorialShown(true)
        settings.onboarding.setPostPairSetupBannerDismissed(true)
        settings.onboarding.setOtherThemesHintShown(true)
        val restarted = BaseAppSettings(kv).onboarding
        assertTrue(restarted.welcomeTutorialShown.value && restarted.postPairSetupBannerDismissed.value && restarted.otherThemesHintShown.value)
        settings.resetToDefaults()
        assertTrue(settings.onboarding.welcomeTutorialShown.value)
        assertFalse(settings.onboarding.postPairSetupBannerDismissed.value)
        assertFalse(settings.onboarding.otherThemesHintShown.value)
        assertTrue(BaseAppSettings(kv).onboarding.welcomeTutorialShown.value)
    }

    @Test
    fun backgroundSwitchesStartOnAndComeBackOnAfterReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        assertTrue(settings.background.serviceWatchdog.value && settings.background.autoLaunchOnReboot.value)
        settings.background.setServiceWatchdog(false)
        settings.background.setAutoLaunchOnReboot(false)
        assertFalse(BaseAppSettings(kv).background.serviceWatchdog.value)
        assertFalse(BaseAppSettings(kv).background.autoLaunchOnReboot.value)
        settings.resetToDefaults()
        assertTrue(settings.background.serviceWatchdog.value && settings.background.autoLaunchOnReboot.value)
    }

    @Test
    fun backupConfigAndDeviceDetailsAreKeptAndLostOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val first = DeviceDetailsDisplayPreferences.defaults()
        settings.backup.updateConfig { it.copy(enabled = !it.enabled) }
        val changed = settings.backup.config.value
        assertEquals(changed, BaseAppSettings(kv).backup.config.value)
        settings.deviceDetails.setDisplayPreferences(first)
        settings.resetToDefaults()
        assertEquals(com.fileapex.domain.backup.BackupConfig(), settings.backup.config.value)
        assertEquals(DeviceDetailsDisplayPreferences.defaults(), settings.deviceDetails.displayPreferences.value)
    }

    @Test
    fun friendsOptionsAndTheirKeyAreKeptAndLostOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.friends.setHideIp(true)
        settings.friends.setMaxFileMb(-5)
        settings.friends.setSecretKeyBase64("  key  ")
        settings.friends.setGuestLinkConsent(2)
        settings.friends.setIntroSeen(true)
        settings.friends.setRemovePhotoData(true)
        val restarted = BaseAppSettings(kv).friends
        assertTrue(restarted.hideIp())
        assertEquals(0, restarted.maxFileMb())
        assertEquals("key", restarted.secretKeyBase64())
        assertEquals(2, restarted.guestLinkConsent.value)
        assertTrue(restarted.introSeen())
        assertTrue(restarted.removePhotoData.value)
        settings.resetToDefaults()
        assertFalse(settings.friends.hideIp())
        assertFalse(settings.friends.removePhotoData.value)
        assertEquals("", settings.friends.secretKeyBase64())
        assertEquals(0, settings.friends.guestLinkConsent.value)
    }

    @Test
    fun keysLiveWithTheirOwnerAndAreTrimmedAndClearedOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.clipboard.setPrivateKeyBase64(" c ")
        settings.irohSwitches.setSecretKeyBase64(" i ")
        settings.irohSwitches.setPeersJson("[1]")
        settings.cluster.setRecordKeyJson(" r ")
        settings.cluster.setKickHandledVersion(7L)
        settings.localKeys.setDbFieldKeyBase64(" d ")
        settings.localKeys.setDiagnosticsPrivateKeyBase64(" g ")
        val restarted = BaseAppSettings(kv)
        assertEquals("c", restarted.clipboard.privateKeyBase64())
        assertEquals("i", restarted.irohSwitches.secretKeyBase64())
        assertEquals("[1]", restarted.irohSwitches.peersJson())
        assertEquals("r", restarted.cluster.recordKeyJson())
        assertEquals(7L, restarted.cluster.kickHandledVersion())
        assertEquals("d", restarted.localKeys.dbFieldKeyBase64())
        assertEquals("g", restarted.localKeys.diagnosticsPrivateKeyBase64())
        settings.resetToDefaults()
        assertEquals("", settings.clipboard.privateKeyBase64())
        assertEquals("", settings.localKeys.diagnosticsPrivateKeyBase64())
        assertEquals("", settings.localKeys.dbFieldKeyBase64())
    }

    @Test
    fun liveTransferBulletinPurgeActiveDeviceAndAdvancedAreKeptAndLostOnReset() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        settings.notifications.setLiveTransferCapsuleEnabled(false)
        settings.notifications.setLiveTransferShowQueueEnabled(true)
        val purge = BulletinRemoteFilePurgePreference.entries.first { it != BulletinRemoteFilePurgePreference.UNCONFIGURED }
        settings.bulletin.setRemoteFilePurgePreference(purge)
        settings.pairLink.setActiveDeviceId("dev-9")
        settings.settingsGroups.setShowAdvanced(true)
        val restarted = BaseAppSettings(kv)
        assertFalse(restarted.notifications.liveTransferCapsuleEnabled.value)
        assertTrue(restarted.notifications.liveTransferShowQueueEnabled.value)
        assertEquals(purge, restarted.bulletin.remoteFilePurgePreference.value)
        assertEquals("dev-9", restarted.pairLink.activeDeviceId.value)
        assertTrue(restarted.pairLink.chosenAt.value > 0L)
        assertTrue(restarted.settingsGroups.showAdvanced.value)
        settings.resetToDefaults()
        assertTrue(settings.notifications.liveTransferCapsuleEnabled.value)
        assertFalse(settings.notifications.liveTransferShowQueueEnabled.value)
        assertEquals(BulletinRemoteFilePurgePreference.UNCONFIGURED, settings.bulletin.remoteFilePurgePreference.value)
        assertEquals("", settings.pairLink.activeDeviceId.value)
        assertEquals(0L, settings.pairLink.chosenAt.value)
        assertFalse(settings.settingsGroups.showAdvanced.value)
    }

    @Test
    fun freestyleLayoutIsReachedThroughItsOwnStore() {
        val kv = MemoryKvStore()
        val settings = BaseAppSettings(kv)
        val mode = FreestyleLayoutMode.entries.first { it != FreestyleLayoutMode.DEFAULT }
        settings.freestyle.setLayoutMode(mode)
        settings.freestyle.setNodeOffset(mode, "d", 1f, 2f)
        assertEquals(mode, BaseAppSettings(kv).freestyle.layoutModeFlow.value)
        assertEquals(1f to 2f, BaseAppSettings(kv).freestyle.nodeOffsets(mode).value["d"])
        settings.resetToDefaults()
        assertEquals(FreestyleLayoutMode.DEFAULT, settings.freestyle.layoutModeFlow.value)
        assertTrue(settings.freestyle.nodeOffsets(mode).value.isEmpty())
    }
}
