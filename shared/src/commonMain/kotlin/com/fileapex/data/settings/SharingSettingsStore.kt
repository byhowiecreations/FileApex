package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.fileapex.platform.StorageCategory

/** What this device shares and where it saves received files, beyond its home folder and Downloads. */
class SharingSettingsStore(private val store: SettingsKvStore) {
    private val otherDrives = BooleanSetting(store, KEY_SHARE_OTHER_DRIVES, default = true)
    private val receiveFolderFlow = MutableStateFlow(store.getString(KEY_RECEIVE_FOLDER, ""))
    private val typeFoldersFlow = MutableStateFlow(
        StorageCategory.entries.associateWith { store.getString(typeFolderKey(it), "") }.filterValues { it.isNotEmpty() }
    )
    private val shareTargetOrderFlow = MutableStateFlow(
        if (store.contains(KEY_SHARE_TARGET_ORDER)) {
            val saved = store.getString(KEY_SHARE_TARGET_ORDER, "").split('\n').filter { it.isNotBlank() }
            // Before 0.24.6 an order could not name the Bulletin Board and the share sheet listed it last.
            if (store.contains(KEY_SHARE_TARGET_ORDER_NAMES_BOARD)) saved else ShareTargetOrder.include(saved, ShareTargetOrder.BULLETIN_BOARD)
        } else {
            null
        }
    )
    private val mediaToPhotos = BooleanSetting(store, KEY_SAVE_MEDIA_TO_PHOTOS, default = true)
    private val photosShared = BooleanSetting(store, KEY_SHARE_PHOTOS, default = false)
    private val receiveSubfolder = BooleanSetting(store, KEY_RECEIVE_IN_SUBFOLDER, default = true)
    private val mediaToDcim = BooleanSetting(store, KEY_SAVE_MEDIA_TO_DCIM, default = false)

    /** On by default: paired devices may browse this device's other mounted drives, not only the home folder. */
    val shareOtherDrives: StateFlow<Boolean> = otherDrives.flow

    /** Desktop only: a folder the owner chose to receive files in; empty means the Downloads folder. */
    val receiveFolder: StateFlow<String> = receiveFolderFlow.asStateFlow()

    /** True: received files go into a FileApex folder inside [receiveFolder]. False: straight into the chosen folder. */
    val receiveInSubfolder: StateFlow<Boolean> = receiveSubfolder.flow

    /** Folders the owner chose for received files of one type, whichever device sent them; a type that is missing has none. */
    val receiveTypeFolders: StateFlow<Map<StorageCategory, String>> = typeFoldersFlow.asStateFlow()

    /** iPhone: paired devices may browse the Photos drive; off until the owner allows it. */
    val sharePhotos: StateFlow<Boolean> = photosShared.flow

    /** iPhone: received pictures and videos are also saved into the Photos library. */
    val saveMediaToPhotos: StateFlow<Boolean> = mediaToPhotos.flow

    /** Android only: route received photos, images, and videos to DCIM/FileApex instead of the main receive folder. */
    val saveMediaToDcim: StateFlow<Boolean> = mediaToDcim.flow

    /** Android: the paired devices and the Bulletin Board as the share sheet and launcher shortcuts list them, in order. Null means automatic (most used first). */
    val shareTargetOrder: StateFlow<List<String>?> = shareTargetOrderFlow.asStateFlow()

    fun setShareTargetOrder(order: List<String>?) {
        if (order == null) {
            store.remove(KEY_SHARE_TARGET_ORDER)
        } else {
            store.putBoolean(KEY_SHARE_TARGET_ORDER_NAMES_BOARD, true)
            store.putString(KEY_SHARE_TARGET_ORDER, order.joinToString("\n"))
        }
        shareTargetOrderFlow.value = order
    }

    fun setSharePhotos(enabled: Boolean) = photosShared.set(enabled)

    fun setSaveMediaToPhotos(enabled: Boolean) = mediaToPhotos.set(enabled)

    fun setShareOtherDrives(enabled: Boolean) = otherDrives.set(enabled)

    fun setReceiveFolder(path: String, inSubfolder: Boolean = true) {
        store.putString(KEY_RECEIVE_FOLDER, path)
        receiveFolderFlow.value = path
        receiveSubfolder.set(inSubfolder)
    }

    /** An empty [path] takes the choice back. */
    fun setReceiveTypeFolder(type: StorageCategory, path: String) {
        if (path.isEmpty()) store.remove(typeFolderKey(type)) else store.putString(typeFolderKey(type), path)
        typeFoldersFlow.update { if (path.isEmpty()) it - type else it + (type to path) }
    }

    fun setSaveMediaToDcim(enabled: Boolean) = mediaToDcim.set(enabled)

    fun forgetInMemory() {
        otherDrives.forget()
        receiveFolderFlow.value = ""
        typeFoldersFlow.value = emptyMap()
        shareTargetOrderFlow.value = null
        receiveSubfolder.forget()
        mediaToPhotos.forget()
        photosShared.forget()
        mediaToDcim.forget()
    }

    private companion object {
        fun typeFolderKey(type: StorageCategory) = "receive_folder_${type.key}"

        const val KEY_SHARE_OTHER_DRIVES = "share_other_drives"
        const val KEY_SHARE_TARGET_ORDER = "share_target_order"
        const val KEY_SHARE_TARGET_ORDER_NAMES_BOARD = "share_target_order_names_board"
        const val KEY_RECEIVE_FOLDER = "receive_folder"
        const val KEY_SHARE_PHOTOS = "share_photos"
        const val KEY_SAVE_MEDIA_TO_PHOTOS = "save_media_to_photos"
        const val KEY_RECEIVE_IN_SUBFOLDER = "receive_in_subfolder"
        const val KEY_SAVE_MEDIA_TO_DCIM = "save_media_to_dcim"
    }
}
