package com.fileapex.i18n

import com.fileapex.platform.isPeerUnreachable
import com.fileapex.platform.isSocketTimeout
import com.fileapex.network.RemoteFileUnavailableException
import com.fileapex.network.RemoteFolderUnavailableException
import com.fileapex.platform.ArchiveRefusedException
import com.fileapex.platform.FolderUnreadableException
import kotlinx.io.IOException

/**
 * Maps low-level failures (timeouts, refused connections, full disks) to localized copy.
 * The raw exception text is logged, never shown. Messages already produced via [AppI18n] pass through.
 */
object UserFacingErrors {
    fun message(error: Throwable, fallbackKey: String): String {
        val mappedKey = keyFor(error)
        if (mappedKey != null) {
            println("UserFacingErrors: ${error::class.simpleName} - ${error.message}")
            return AppI18n.t(mappedKey)
        }
        return error.message?.takeIf { it.isNotBlank() } ?: AppI18n.t(fallbackKey)
    }

    /** Localizes persisted raw error strings (for example, queue rows written by older builds). */
    fun messageForRaw(raw: String): String? = keyForText(raw)?.let { AppI18n.t(it) }

    /** True when a peer's TLS layer refused our certificate: it does not trust this device, so no other route will help. */
    fun isPeerRefusal(error: Throwable): Boolean = keyFor(error) == "error_peer_not_trusted"

    private fun keyFor(error: Throwable): String? {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            when (current) {
                is ArchiveRefusedException -> return "error_archive_refused"
                is RemoteFileUnavailableException -> return "error_remote_file_unavailable"
                is RemoteFolderUnavailableException -> return "error_remote_folder_unavailable"
                is FolderUnreadableException -> return "error_local_folder_unreadable"
            }
            if (isSocketTimeout(current)) return "error_peer_timeout"
            if (isPeerUnreachable(current)) return "error_peer_unreachable"
            if (current::class.simpleName.orEmpty().contains("Timeout")) return "error_peer_timeout"
            if (current is IOException) keyForText(current.message.orEmpty())?.let { return it }
            current = current.cause
            depth++
        }
        return null
    }

    private fun keyForText(raw: String): String? {
        val text = raw.lowercase()
        return when {
            text.startsWith("list failed (") -> "error_remote_folder_unavailable"
            "no space left" in text || "enospc" in text -> "error_disk_full"
            "permission denied" in text || "eacces" in text || "eperm" in text || "operation not permitted" in text ->
                "error_storage_permission"
            "certificate_unknown" in text || "certificate unknown" in text || "bad_certificate" in text ||
                "bad certificate" in text -> "error_peer_not_trusted"
            "timed out" in text || "timeout" in text -> "error_peer_timeout"
            "connection refused" in text || "no route to host" in text ||
                "network is unreachable" in text || "host unreachable" in text -> "error_peer_unreachable"
            "connection reset" in text || "broken pipe" in text -> "error_connection_lost"
            else -> null
        }
    }

    private const val MAX_CAUSE_DEPTH = 8
}
