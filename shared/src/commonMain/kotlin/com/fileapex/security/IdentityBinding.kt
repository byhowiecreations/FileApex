package com.fileapex.security

import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.util.DeviceIdentityMarkers
import java.security.MessageDigest
import java.util.Base64
import com.fileapex.util.cancellableCatching

/**
 * New installs derive their device id from the SHA-256 of their identity public key, so an id can only
 * be claimed by the holder of that key. Ids minted before 0.16.5c are random UUIDs and stay as they are:
 * [isDerived] is false for them and they are checked by direct contact only.
 */
object IdentityBinding {
    const val DERIVED_PREFIX = "fx-"
    private const val ID_HEX_CHARS = 32
    private const val HASH_HEX_CHARS = 16
    private const val KEY_BYTES = 32

    fun isDerived(deviceId: String): Boolean = deviceId.trim().startsWith(DERIVED_PREFIX)

    fun deriveDeviceId(publicKeyBase64: String): String =
        DERIVED_PREFIX + digestHex(publicKeyBase64).take(ID_HEX_CHARS)

    /** Same digest as the id, shortened to the width of the stored `publicKeyHash` field. */
    fun keyHash(publicKeyBase64: String): String = digestHex(publicKeyBase64).take(HASH_HEX_CHARS)

    /** True when [deviceId] is key-derived and [publicKeyBase64] is the key it was derived from. */
    fun matches(deviceId: String, publicKeyBase64: String): Boolean =
        publicKeyBase64.isNotBlank() && try {
            deriveDeviceId(publicKeyBase64) == deviceId.trim()
        } catch (_: IllegalArgumentException) {
            false
        }

    /** True for a base64 key of the 32 bytes an identity key has. */
    fun isWellFormedKey(publicKeyBase64: String): Boolean =
        try {
            Base64.getDecoder().decode(publicKeyBase64.trim()).size == KEY_BYTES
        } catch (_: IllegalArgumentException) {
            false
        }

    /**
     * The `publicKeyHash` a node with [deviceId] and [publicKeyBase64] advertises: the key digest for
     * derived ids, the legacy id fingerprint otherwise.
     */
    fun hashFor(deviceId: String, publicKeyBase64: String): String =
        if (isDerived(deviceId) && publicKeyBase64.isNotBlank()) {
            deviceId.trim().removePrefix(DERIVED_PREFIX).take(HASH_HEX_CHARS)
        } else {
            DeviceIdentityMarkers.fingerprint(deviceId)
        }

    fun localHash(deviceId: String): String =
        hashFor(deviceId, cancellableCatching("IdentityBinding: ClipboardE2ee.publicKeyBase64") { ClipboardE2ee.publicKeyBase64() }.getOrDefault(""))

    private fun digestHex(publicKeyBase64: String): String {
        val raw = Base64.getDecoder().decode(publicKeyBase64.trim())
        return MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it) }
    }
}

/**
 * Picks this device's id at load time: keeps a pre-0.16.5c id, otherwise derives it from the key. When a derived id gives
 * way to another because the key changed, [remember] gets the old one before it is overwritten, so the device can tell
 * the cluster who it was.
 */
object LocalIdentityBinding {
    fun resolve(
        storedId: String?,
        fallbackId: () -> String,
        persist: (String) -> Unit,
        remember: (previousId: String) -> Unit = {},
        keptAcrossRotation: () -> String? = { null },
        publicKey: () -> String? = { cancellableCatching("IdentityBinding: ClipboardE2ee.publicKeyBase64") { ClipboardE2ee.publicKeyBase64() }.getOrNull() }
    ): String {
        val stored = storedId?.trim().orEmpty()
        if (stored.isNotEmpty() && !IdentityBinding.isDerived(stored)) return stored
        val key = publicKey()
        if (stored.isNotEmpty() && key != null && KeptIdentity.matches(keptAcrossRotation(), stored, key)) return stored
        val derived = key?.let { cancellableCatching("IdentityBinding: IdentityBinding.deriveDeviceId") { IdentityBinding.deriveDeviceId(it) }.getOrNull() }
        val resolved = derived ?: stored.ifEmpty { fallbackId() }
        if (resolved != stored) {
            if (stored.isNotEmpty() && derived != null) remember(stored)
            persist(resolved)
        }
        return resolved
    }
}

/**
 * Written before this device's E2EE key is rotated: the id it keeps and the hash of the key it keeps it for. The stored
 * id is kept only while the current key is that one, so a wiped device with a new key still gets a new id.
 */
object KeptIdentity {
    fun encode(deviceId: String, publicKeyBase64: String): String = "${deviceId.trim()}|${IdentityBinding.keyHash(publicKeyBase64)}"

    fun matches(marker: String?, deviceId: String, publicKeyBase64: String): Boolean =
        marker != null && cancellableCatching("KeptIdentity.matches") { marker == encode(deviceId, publicKeyBase64) }.getOrDefault(false)
}
