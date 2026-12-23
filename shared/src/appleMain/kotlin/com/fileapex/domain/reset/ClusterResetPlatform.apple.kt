package com.fileapex.domain.reset

import com.fileapex.data.identity.IDENTITY_SUITE
import com.fileapex.data.settings.AppleSettingsKvStore
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.security.tls.AppleSigningKeyStore
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.util.cancellableCatching

/**
 * An iOS app cannot restart itself, so like the desktop it keeps running through a wipe: the manager has the TLS and
 * signing keys renewed afterwards. The settings and the E2EE key are cleared by the manager before this runs.
 */
actual object ClusterResetPlatform {
    actual val keepsAppRunning: Boolean get() = true

    actual fun eraseKeystoreAndSecureStorage() {
        cancellableCatching("ClusterResetPlatform.apple: erasing the TLS key") { AppleTlsIdentityStore.delete() }
        cancellableCatching("ClusterResetPlatform.apple: erasing the signing key") { AppleSigningKeyStore.erase() }
        AppleSettingsKvStore(IDENTITY_SUITE).clear()
    }

    actual fun stateResetAndRestart() {
        ServerLifecycleManager.stop(fast = true)
    }
}
