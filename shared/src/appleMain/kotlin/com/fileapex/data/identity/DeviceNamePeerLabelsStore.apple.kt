package com.fileapex.data.identity

import com.fileapex.data.seal.SealedText
import com.fileapex.data.settings.AppleSettingsKvStore

private const val KEY_LABELS = "peer_labels"
private const val PURPOSE = "peer-labels"

private val labelsStore by lazy { AppleSettingsKvStore(IDENTITY_SUITE) }

actual internal fun readPeerDeviceNameLabels(): StoredPeerLabels {
    val stored = labelsStore.getString(KEY_LABELS, "")
    if (stored.isEmpty()) return StoredPeerLabels(emptyList(), true)
    val plain = SealedText.open(PURPOSE, stored) ?: return StoredPeerLabels(emptyList(), false)
    return StoredPeerLabels(DeviceNamePeerLabelsStore.decode(plain), true)
}

actual internal fun persistPeerDeviceNameLabels(labels: List<PeerDeviceNameLabel>) {
    if (labels.isEmpty()) {
        labelsStore.remove(KEY_LABELS)
        return
    }
    val sealed = checkNotNull(SealedText.seal(PURPOSE, DeviceNamePeerLabelsStore.encode(labels))) { "Peer labels could not be saved: the key store is locked" }
    labelsStore.putString(KEY_LABELS, sealed)
}
