package com.fileapex.domain.transfer

import com.fileapex.platform.generateDeviceId
import com.fileapex.util.sha256Hex

/**
 * A queued item keeps one transaction id per file and device across every retry, so the receiver's journal
 * recognises a file it already finished instead of taking it again as a new transfer.
 */
object TransferTransactionIds {
    fun forQueueRow(queueRowId: String, sourceKey: String, deviceId: String): String =
        sha256Hex("$queueRowId\n$sourceKey\n$deviceId".encodeToByteArray()).take(32)

    fun forSend(queueRowId: String?, sourceKey: String, deviceId: String): String =
        if (queueRowId.isNullOrBlank()) generateDeviceId() else forQueueRow(queueRowId, sourceKey, deviceId)
}
