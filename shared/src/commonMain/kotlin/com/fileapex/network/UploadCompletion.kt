package com.fileapex.network

import com.fileapex.i18n.AppI18n

/**
 * The last step of a segmented upload: the receiver checks the whole part file against its hash and renames it, work that grows
 * with the file. A timeout here says nothing about whether the receiver finished, so it is settled by asking for the transfer's state.
 */
internal object UploadCompletion {
    /** What the receiver is assumed to hash at least, bytes per second: a phone with its display off. */
    private const val SLOWEST_FINALIZE_BYTES_PER_SECOND = 8L * 1024 * 1024

    fun timeoutMs(totalSize: Long): Long =
        FileApexClient.PEER_REQUEST_TIMEOUT_MS + totalSize.coerceAtLeast(0L) * 1000L / SLOWEST_FINALIZE_BYTES_PER_SECOND

    /** True when the upload is complete on the receiver, false when another round is needed; throws when it failed. */
    suspend fun finish(post: suspend () -> PeerBoundHttpResponse, state: suspend () -> SegmentStateResponse): Boolean {
        val response = try {
            post()
        } catch (failure: PeerUnreachableException) {
            val settled = try {
                state()
            } catch (_: PeerUnreachableException) {
                throw failure
            }
            return settled.complete
        }
        return when {
            response.statusCode in 200..299 -> true
            response.statusCode == 403 -> error(AppI18n.t("pin_required_open_device"))
            response.statusCode == 409 -> false
            else -> error("${AppI18n.t("upload_failed")} (${response.statusCode})")
        }
    }
}
