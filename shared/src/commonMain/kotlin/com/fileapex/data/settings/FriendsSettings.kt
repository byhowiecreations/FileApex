package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Friends and guest links: what a friend may take, the keys pinned for them, and the consent given for guest links. */
class FriendsSettings(private val store: SettingsKvStore) {
    private val guestConsentFlow = MutableStateFlow(store.getInt(BaseAppSettings.KEY_GUEST_LINK_CONSENT, 0))

    val guestLinkConsent: StateFlow<Int> = guestConsentFlow.asStateFlow()

    fun setGuestLinkConsent(value: Int) {
        store.putInt(BaseAppSettings.KEY_GUEST_LINK_CONSENT, value)
        guestConsentFlow.value = value
    }

    private val removePhotoDataFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_REMOVE_PHOTO_DATA, false))

    /** Photos that go to a friend or a guest link leave without their location and camera details. */
    val removePhotoData: StateFlow<Boolean> = removePhotoDataFlow.asStateFlow()

    fun setRemovePhotoData(value: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_REMOVE_PHOTO_DATA, value)
        removePhotoDataFlow.value = value
    }

    fun secretKeyBase64(): String = store.getString(BaseAppSettings.KEY_FRIENDS_SECRET_KEY, "")

    fun setSecretKeyBase64(value: String) {
        store.putString(BaseAppSettings.KEY_FRIENDS_SECRET_KEY, value.trim())
    }

    fun hideIp(): Boolean = store.getBoolean(BaseAppSettings.KEY_FRIENDS_HIDE_IP, false)

    fun setHideIp(value: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_FRIENDS_HIDE_IP, value)
    }

    fun pinnedKeys(): String = store.getString(BaseAppSettings.KEY_FRIENDS_PINNED, "")

    fun setPinnedKeys(value: String) = store.putString(BaseAppSettings.KEY_FRIENDS_PINNED, value)

    fun maxFileMb(): Int = store.getInt(BaseAppSettings.KEY_FRIENDS_MAX_FILE_MB, 100)

    fun setMaxFileMb(value: Int) = store.putInt(BaseAppSettings.KEY_FRIENDS_MAX_FILE_MB, value.coerceAtLeast(0))

    fun introSeen(): Boolean = store.getBoolean(BaseAppSettings.KEY_FRIENDS_INTRO_SEEN, false)

    fun setIntroSeen(value: Boolean) {
        store.putBoolean(BaseAppSettings.KEY_FRIENDS_INTRO_SEEN, value)
    }

    fun forgetInMemory() {
        guestConsentFlow.value = 0
        removePhotoDataFlow.value = false
    }
}
