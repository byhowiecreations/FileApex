package com.fileapex.data.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveMediaToPhotosSettingTest {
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
    fun receivedMediaGoesToPhotosUntilTheOwnerSwitchesItOffAndTheChoiceIsKept() {
        val store = MemoryKvStore()
        assertTrue(BaseAppSettings(store).sharing.saveMediaToPhotos.value)
        BaseAppSettings(store).sharing.setSaveMediaToPhotos(false)
        assertFalse(BaseAppSettings(store).sharing.saveMediaToPhotos.value)
    }

    @Test
    fun photosAreNotSharedWithPairedDevicesUntilTheOwnerAllowsIt() {
        val store = MemoryKvStore()
        assertFalse(BaseAppSettings(store).sharing.sharePhotos.value)
        BaseAppSettings(store).sharing.setSharePhotos(true)
        assertTrue(BaseAppSettings(store).sharing.sharePhotos.value)
    }
}
