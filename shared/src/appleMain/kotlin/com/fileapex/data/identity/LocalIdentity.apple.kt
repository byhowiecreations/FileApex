package com.fileapex.data.identity

import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.data.seal.SealedText
import com.fileapex.data.settings.AppleSettingsKvStore
import com.fileapex.platform.AppleDeviceInfo
import com.fileapex.platform.defaultStorageRoot
import com.fileapex.platform.generateDeviceId
import com.fileapex.platform.platformDeviceName
import com.fileapex.security.KeptIdentity
import com.fileapex.security.LocalIdentityBinding
import platform.Foundation.NSProcessInfo

internal const val IDENTITY_SUITE = "com.fileapex.identity"
private const val KEY_ID = "device_id"
private const val KEY_PREVIOUS_ID = "previous_device_id"
private const val KEY_KEPT = "kept_identity"
private const val KEY_NAME = "device_name"
private const val NAME_PURPOSE = "identity:$KEY_NAME"

private val identityStore by lazy { AppleSettingsKvStore(IDENTITY_SUITE) }

// The device name is sealed. The random device id and the previous id stay plain on purpose: a failed read of a sealed id
// would make loadLocalIdentity() invent a new one and break its binding to the E2EE key.
actual fun loadLocalIdentity(): LocalIdentity {
    val deviceId = LocalIdentityBinding.resolve(
        storedId = identityStore.getString(KEY_ID, "").ifEmpty { null },
        fallbackId = ::generateDeviceId,
        persist = { id -> identityStore.putString(KEY_ID, id) },
        remember = { previous -> identityStore.putString(KEY_PREVIOUS_ID, previous) },
        keptAcrossRotation = { identityStore.getString(KEY_KEPT, "").ifEmpty { null } }
    )
    val rawName = identityStore.getString(KEY_NAME, "")
    val storedName = if (rawName.isEmpty()) "" else SealedText.open(NAME_PURPOSE, rawName)?.trim().orEmpty()
    return LocalIdentity(
        deviceId = deviceId,
        deviceName = storedName.ifBlank { platformDeviceName() },
        rootPath = defaultStorageRoot(),
        sharePort = AppleDeviceInfo.sharePort(NSProcessInfo.processInfo.environment),
        previousDeviceId = identityStore.getString(KEY_PREVIOUS_ID, "").trim(),
        deviceNameReadable = storedName.isNotBlank() || rawName.isEmpty()
    )
}

actual fun clearPreviousDeviceId() = identityStore.remove(KEY_PREVIOUS_ID)

actual fun keepIdentityAcrossRotation(deviceId: String, publicKeyBase64: String) =
    identityStore.putString(KEY_KEPT, KeptIdentity.encode(deviceId, publicKeyBase64))

actual fun updateLocalDeviceName(newName: String) {
    val trimmed = newName.trim()
    require(trimmed.isNotEmpty()) { com.fileapex.i18n.AppI18n.t("device_name_empty") }
    val sealed = checkNotNull(SealedText.seal(NAME_PURPOSE, trimmed)) { "The device name could not be saved: the key store is locked" }
    check(sealed.startsWith(FieldSealer.PREFIX)) { "The device name was not sealed" }
    identityStore.putString(KEY_NAME, sealed)
}
