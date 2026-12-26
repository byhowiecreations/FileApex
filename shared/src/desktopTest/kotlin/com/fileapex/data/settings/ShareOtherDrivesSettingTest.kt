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

    @Test
    fun aFolderPerFileTypeIsKeptAndCanBeTakenBack() {
        val store = MemoryKvStore()
        val images = com.fileapex.platform.StorageCategory.Images
        BaseAppSettings(store).sharing.setReceiveTypeFolder(images, "/Volumes/Backup/Photos")
        org.junit.Assert.assertEquals(mapOf(images to "/Volumes/Backup/Photos"), BaseAppSettings(store).sharing.receiveTypeFolders.value)
        BaseAppSettings(store).sharing.setReceiveTypeFolder(images, "")
        assertTrue(BaseAppSettings(store).sharing.receiveTypeFolders.value.isEmpty())
    }

    @Test
    fun saveMediaToDcimDefaultsOffAndPersists() {
        val store = MemoryKvStore()
        val settings = BaseAppSettings(store)
        assertFalse(settings.sharing.saveMediaToDcim.value)
        settings.sharing.setSaveMediaToDcim(true)
        assertTrue(BaseAppSettings(store).sharing.saveMediaToDcim.value)
        settings.sharing.forgetInMemory()
        assertFalse(settings.sharing.saveMediaToDcim.value)
    }

    @Test
    fun mediaRoutingSendsOnlyImagesAndVideosToDcimWhenEnabled() {
        val dcim = "/storage/emulated/0/DCIM/FileApex"
        val general = "/storage/emulated/0/Download/FileApex"
        org.junit.Assert.assertEquals(general, com.fileapex.platform.DownloadsPaths.route("photo.jpg", general, dcim, enabled = false))
        org.junit.Assert.assertEquals(dcim, com.fileapex.platform.DownloadsPaths.route("photo.jpg", general, dcim, enabled = true))
        org.junit.Assert.assertEquals(dcim, com.fileapex.platform.DownloadsPaths.route("clip.mp4", general, dcim, enabled = true))
        org.junit.Assert.assertEquals(general, com.fileapex.platform.DownloadsPaths.route("doc.pdf", general, dcim, enabled = true))
        org.junit.Assert.assertEquals(general, com.fileapex.platform.DownloadsPaths.route("song.mp3", general, dcim, enabled = true))
        org.junit.Assert.assertEquals(general, com.fileapex.platform.DownloadsPaths.route("photo.jpg", general, null, enabled = true))
    }
}
