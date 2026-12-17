package com.fileapex.ui.arrival

data class ArrivalBatch(
    val fileNames: List<String>,
    val localPaths: List<String>,
    val senderName: String?
)

/**
 * Coalesces files arriving in a short burst into one fanned stack arrival, capped at [maxWaitMs]
 * so a large multi-file transfer shows promptly instead of starving. Pure time logic, testable without timers.
 */
class ArrivalBatcher(
    private val windowMs: Long = 300L,
    private val maxWaitMs: Long = 650L
) {
    private val names = ArrayList<String>()
    private val paths = ArrayList<String>()
    private var sender: String? = null
    private var firstAtMs: Long = 0L
    private var lastAtMs: Long = 0L

    fun add(fileNames: List<String>, localPaths: List<String>, senderName: String?, nowMs: Long) {
        if (fileNames.isEmpty()) return
        if (names.isEmpty()) firstAtMs = nowMs
        lastAtMs = nowMs
        names.addAll(fileNames)
        paths.addAll(localPaths)
        if (!senderName.isNullOrBlank()) sender = senderName
    }

    fun hasPending(): Boolean = names.isNotEmpty()

    fun nextDueMs(): Long {
        if (names.isEmpty()) return Long.MAX_VALUE
        return minOf(lastAtMs + windowMs, firstAtMs + maxWaitMs)
    }

    fun flushIfDue(nowMs: Long): ArrivalBatch? {
        if (names.isEmpty() || nowMs < nextDueMs()) return null
        val batch = ArrivalBatch(names.toList(), paths.toList(), sender)
        names.clear()
        paths.clear()
        sender = null
        firstAtMs = 0L
        lastAtMs = 0L
        return batch
    }
}
