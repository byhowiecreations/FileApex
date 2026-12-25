package com.fileapex.data.settings

import com.fileapex.domain.clipboard.ClipboardSharePolicy
import com.fileapex.push.PushAddress

/** Which devices hold this iPhone's push address, and the addresses other iPhones gave this device. */
class PushSettings(private val store: SettingsKvStore) {
    fun holders(): Set<String> = ClipboardSharePolicy.parseDeviceIdSet(store.getString(KEY_HOLDERS, ""))

    fun setHolders(deviceIds: Set<String>) = store.putString(KEY_HOLDERS, ClipboardSharePolicy.encodeDeviceIdSet(deviceIds))

    fun peer(deviceId: String): PushAddress? {
        val stored = store.getString(KEY_PEER + deviceId, "")
        return PushAddress(stored.removePrefix(SANDBOX_MARK), stored.startsWith(SANDBOX_MARK)).takeIf { it.isValid && !it.isEmpty }
    }

    /** An empty address takes the stored one back; one that is not an address changes nothing. */
    fun putPeer(deviceId: String, address: PushAddress) {
        if (!address.isValid) return
        if (address.isEmpty) forgetPeer(deviceId)
        else store.putString(KEY_PEER + deviceId, if (address.sandbox) SANDBOX_MARK + address.token else address.token)
    }

    fun forgetPeer(deviceId: String) = store.remove(KEY_PEER + deviceId)

    private companion object {
        const val KEY_HOLDERS = "push_address_holders"
        const val KEY_PEER = "push_address_of_"
        const val SANDBOX_MARK = "sandbox:"
    }
}
