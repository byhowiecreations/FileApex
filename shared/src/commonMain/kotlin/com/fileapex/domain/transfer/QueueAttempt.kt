package com.fileapex.domain.transfer

import com.fileapex.i18n.AppI18n

/** What one device still misses after an attempt, and why. */
internal data class QueueRemainder(
    val deviceId: String,
    val missing: List<MultiCopySource>,
    val reason: String,
    val ending: Ending,
    val someArrived: Boolean
) {
    enum class Ending { Unreachable, CancelledByReceiver, Refused }

    /** Nothing arrived because the device did not answer: it waits together with the devices nobody tried. */
    val justWaits: Boolean get() = ending == Ending.Unreachable && !someArrived
}

/** The outcome of one attempt at a queue row. A device is served only when every file reached it. */
internal class QueueAttempt(val delivered: Set<String>, val remainders: List<QueueRemainder>) {
    companion object {
        /** [results] come in the order of [sources]. */
        fun of(sources: List<MultiCopySource>, results: List<MultiCopyResult>, deviceIds: List<String>): QueueAttempt {
            val outcomes = sources.zip(results)
            val remainders = deviceIds.mapNotNull { id ->
                val failed = outcomes.filter { (_, result) -> id in result.failures }
                if (failed.isEmpty()) return@mapNotNull null
                val (source, result) = failed.firstOrNull { (_, result) -> id !in result.unreachableDeviceIds } ?: failed.first()
                val why = if (source.listingError != null) AppI18n.t("unable_to_open_folder") else result.failures.getValue(id)
                QueueRemainder(
                    deviceId = id,
                    missing = failed.map { it.first },
                    reason = "${source.fileName}: $why",
                    ending = when {
                        failed.any { (_, result) -> id in result.cancelledByReceiverDeviceIds } -> QueueRemainder.Ending.CancelledByReceiver
                        failed.any { (_, result) -> id in result.unreachableDeviceIds } -> QueueRemainder.Ending.Unreachable
                        else -> QueueRemainder.Ending.Refused
                    },
                    someArrived = failed.size < outcomes.size
                )
            }
            return QueueAttempt(deviceIds.toSet() - remainders.map { it.deviceId }.toSet(), remainders)
        }

        /** The attempt ended before any result, for example because a file could not be read. */
        fun failed(sources: List<MultiCopySource>, deviceIds: List<String>, reason: String) = QueueAttempt(
            emptySet(),
            deviceIds.map { QueueRemainder(it, sources, reason, QueueRemainder.Ending.Refused, someArrived = false) }
        )
    }
}
