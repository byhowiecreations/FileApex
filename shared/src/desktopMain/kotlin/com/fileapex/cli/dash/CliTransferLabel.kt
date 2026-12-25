package com.fileapex.cli.dash

import com.fileapex.domain.transfer.LiveTransferStats

/** The running file with the arrow pointing to the receiving side; empty when nothing runs. */
internal fun cliTransferSummary(stats: LiveTransferStats, isTransferring: Boolean): String {
    val file = stats.currentFileName
    val peer = stats.destinationDeviceName
    return when {
        file.isBlank() -> if (isTransferring) "In-flight transfer" else ""
        peer.isBlank() -> file
        else -> "$file ${if (stats.isReceiving) "<-" else "->"} $peer"
    }
}

/** The dashboard's one line about the running transfer. */
internal fun cliTransferLabel(stats: LiveTransferStats, isTransferring: Boolean): String {
    val summary = cliTransferSummary(stats, isTransferring)
    return if (summary.isBlank()) "" else "${if (stats.isReceiving) "Receiving" else "Sending"}: $summary"
}
