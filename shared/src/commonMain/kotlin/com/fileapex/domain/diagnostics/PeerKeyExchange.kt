package com.fileapex.domain.diagnostics

import com.fileapex.i18n.AppI18n
import com.fileapex.network.PeerVersionGate

/** The key exchange a peer supports, read from its version and platform: Android's bundled TLS library stops at ML-KEM-768, everything else reaches ML-KEM-1024. */
object PeerKeyExchange {
    fun summary(app: AppDiagnostics, platform: String): String = when {
        app.versionName.isBlank() -> "-"
        PeerVersionGate.requiresUpdate(app.versionName) -> AppI18n.t("key_exchange_update", PeerVersionGate.MINIMUM_VERSION)
        platform.contains("android", ignoreCase = true) -> AppI18n.t("key_exchange_pq_768")
        else -> AppI18n.t("key_exchange_pq_1024")
    }
}
