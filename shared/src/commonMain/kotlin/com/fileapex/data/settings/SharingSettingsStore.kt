package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What this device shares and where it saves received files, beyond its home folder and Downloads. */
class SharingSettingsStore(private val store: SettingsKvStore) {
    private val otherDrives = BooleanSetting(store, KEY_SHARE_OTHER_DRIVES, default = true)
    private val receiveFolderFlow = MutableStateFlow(store.getString(KEY_RECEIVE_FOLDER, ""))
    private val receiveSubfolder = BooleanSetting(store, KEY_RECEIVE_IN_SUBFOLDER, default = true)

    /** On by default: paired devices may browse this device's other mounted drives, not only the home folder. */
    val shareOtherDrives: StateFlow<Boolean> = otherDrives.flow

    /** Desktop only: a folder the owner chose to receive files in; empty means the Downloads folder. */
    val receiveFolder: StateFlow<String> = receiveFolderFlow.asStateFlow()

    /** True: received files go into a FileApex folder inside [receiveFolder]. False: straight into the chosen folder. */
    val receiveInSubfolder: StateFlow<Boolean> = receiveSubfolder.flow

    fun setShareOtherDrives(enabled: Boolean) = otherDrives.set(enabled)

    fun setReceiveFolder(path: String, inSubfolder: Boolean = true) {
        store.putString(KEY_RECEIVE_FOLDER, path)
        receiveFolderFlow.value = path
        receiveSubfolder.set(inSubfolder)
    }

    fun forgetInMemory() {
        otherDrives.forget()
        receiveFolderFlow.value = ""
        receiveSubfolder.forget()
    }

    private companion object {
        const val KEY_SHARE_OTHER_DRIVES = "share_other_drives"
        const val KEY_RECEIVE_FOLDER = "receive_folder"
        const val KEY_RECEIVE_IN_SUBFOLDER = "receive_in_subfolder"
    }
}
