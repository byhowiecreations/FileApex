package com.fileapex.domain.diagnostics

import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.i18n.AppI18n
import com.fileapex.network.PeerVersionGate

/**
 * The key exchange a peer supports, read from its version and platform: Android's bundled TLS library and Apple's own stop at
 * ML-KEM-768, everything else reaches ML-KEM-1024. Apple's has it from iOS 26 on.
 */
object PeerKeyExchange {
    fun summary(app: AppDiagnostics, platform: String, systemVersion: String = ""): String = when {
        app.versionName.isBlank() -> "-"
        PeerVersionGate.requiresUpdate(app.versionName) -> AppI18n.t("key_exchange_update", PeerVersionGate.MINIMUM_VERSION)
        platform.contains("android", ignoreCase = true) -> AppI18n.t("key_exchange_pq_768")
        PeerPlatform.isIphoneOrIpad(platform) -> iphone(systemVersion)
        else -> AppI18n.t("key_exchange_pq_1024")
    }

    /** [systemVersion] is Apple's own wording, "Version 18.6 (Build 22G86)". */
    private fun iphone(systemVersion: String): String {
        val major = Regex("\\d+").find(systemVersion)?.value?.toIntOrNull() ?: return "-"
        return AppI18n.t(if (major >= FIRST_POST_QUANTUM_IOS) "key_exchange_pq_768" else "key_exchange_classical")
    }

    private const val FIRST_POST_QUANTUM_IOS = 26
}
