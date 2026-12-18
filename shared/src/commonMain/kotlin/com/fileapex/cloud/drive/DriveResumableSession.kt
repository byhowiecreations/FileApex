package com.fileapex.cloud.drive

/** What Google's resumable upload sessions answer, in one place for the upload loop and the restart probe. */
object DriveResumableSession {
    sealed interface Probe {
        data class Resume(val offset: Long) : Probe
        data object Complete : Probe
        data object Expired : Probe
        data object Retry : Probe
    }

    /** Reads the answer to a `Content-Range: bytes *` probe of an existing session. */
    fun interpretProbe(status: Int, rangeHeader: String?, totalBytes: Long): Probe = when (status) {
        200, 201 -> Probe.Complete
        308 -> nextOffset(rangeHeader, fallback = 0L).let { Probe.Resume(if (it in 0..totalBytes) it else 0L) }
        404, 410 -> Probe.Expired
        else -> Probe.Retry
    }

    /** `Range: bytes=0-N` means Drive holds N+1 bytes. */
    fun nextOffset(rangeHeader: String?, fallback: Long): Long {
        val end = rangeHeader?.substringAfter("-")?.toLongOrNull() ?: return fallback
        return end + 1
    }

    /** A client error other than timeout or throttling will not pass on a retry, so the pending job ends. */
    fun isFatalStatus(status: Int): Boolean = status in 400..499 && status != 408 && status != 429
}
