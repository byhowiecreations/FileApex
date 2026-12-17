package com.fileapex.data.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareOtherDrivesSettingTest {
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
    fun otherDrivesAreSharedUntilTheOwnerSwitchesThemOff() {
        val store = MemoryKvStore()
        val settings = BaseAppSettings(store)
        assertTrue(settings.sharing.shareOtherDrives.value)
        settings.sharing.setShareOtherDrives(false)
        assertFalse(settings.sharing.shareOtherDrives.value)
        assertFalse(BaseAppSettings(store).sharing.shareOtherDrives.value)
    }

    @Test
    fun theReceiveFolderIsUnsetUntilChosenAndIsKept() {
        val store = MemoryKvStore()
        val settings = BaseAppSettings(store)
        org.junit.Assert.assertEquals("", settings.sharing.receiveFolder.value)
        settings.sharing.setReceiveFolder("/Volumes/Backup/Transfers")
        org.junit.Assert.assertEquals("/Volumes/Backup/Transfers", BaseAppSettings(store).sharing.receiveFolder.value)
        org.junit.Assert.assertTrue(BaseAppSettings(store).sharing.receiveInSubfolder.value)
        settings.sharing.setReceiveFolder("/Volumes/Backup/Transfers", inSubfolder = false)
        org.junit.Assert.assertFalse(BaseAppSettings(store).sharing.receiveInSubfolder.value)
        settings.sharing.setReceiveFolder("")
        org.junit.Assert.assertEquals("", BaseAppSettings(store).sharing.receiveFolder.value)
        org.junit.Assert.assertTrue(BaseAppSettings(store).sharing.receiveInSubfolder.value)
    }
}
