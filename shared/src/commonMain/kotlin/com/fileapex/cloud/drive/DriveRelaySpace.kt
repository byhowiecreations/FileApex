package com.fileapex.cloud.drive

import com.fileapex.i18n.AppI18n

/**
 * What a Drive Relay send or receive needs, in Google Drive space and in local disk space, and the plain-words reason when it
 * does not fit. A null free-space figure means unknown or unlimited and never blocks.
 */
object DriveRelaySpace {
    sealed interface Verdict {
        data object Fits : Verdict
        data class DriveFull(val neededBytes: Long, val freeBytes: Long) : Verdict
        data class SenderDiskFull(val neededBytes: Long, val freeBytes: Long) : Verdict
        data class ReceiverDiskFull(val neededBytes: Long, val freeBytes: Long) : Verdict
    }

    fun storedBytes(plainBytes: Long, encrypt: Boolean): Long =
        if (encrypt) DriveRelayCrypto.encryptedSize(plainBytes) else plainBytes

    fun driveBytesNeeded(plainSizes: List<Long>, encrypt: Boolean): Long =
        plainSizes.sumOf { storedBytes(it.coerceAtLeast(0L), encrypt) }

    /** The sender seals one file at a time and removes the copy after its upload. */
    fun senderTempBytesNeeded(plainSizes: List<Long>, encrypt: Boolean): Long =
        if (!encrypt) 0L else plainSizes.maxOfOrNull { storedBytes(it.coerceAtLeast(0L), true) } ?: 0L

    /** While decrypting, the encrypted download and the decrypted file exist together. */
    fun receiverBytesNeeded(plainBytes: Long, storedBytes: Long, encrypted: Boolean): Long =
        if (encrypted) storedBytes + plainBytes else plainBytes

    fun checkSend(
        plainSizes: List<Long>,
        encrypt: Boolean,
        driveFreeBytes: Long?,
        senderFreeBytes: Long?
    ): Verdict {
        val driveNeeded = driveBytesNeeded(plainSizes, encrypt)
        if (driveFreeBytes != null && driveNeeded > driveFreeBytes) return Verdict.DriveFull(driveNeeded, driveFreeBytes)
        val tempNeeded = senderTempBytesNeeded(plainSizes, encrypt)
        if (senderFreeBytes != null && tempNeeded > senderFreeBytes) return Verdict.SenderDiskFull(tempNeeded, senderFreeBytes)
        return Verdict.Fits
    }

    fun checkReceive(
        plainBytes: Long,
        storedBytes: Long,
        encrypted: Boolean,
        freeBytes: Long?,
        alreadyOnDiskBytes: Long = 0L
    ): Verdict {
        if (freeBytes == null) return Verdict.Fits
        val needed = (receiverBytesNeeded(plainBytes, storedBytes, encrypted) - alreadyOnDiskBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
        return if (needed > freeBytes) Verdict.ReceiverDiskFull(needed, freeBytes) else Verdict.Fits
    }

    fun explain(verdict: Verdict): String? = when (verdict) {
        Verdict.Fits -> null
        is Verdict.DriveFull -> AppI18n.t(
            "relay_space_drive",
            DriveRelayPolicy.formatBytesLabel(verdict.neededBytes),
            DriveRelayPolicy.formatBytesLabel(verdict.freeBytes)
        )
        is Verdict.SenderDiskFull -> AppI18n.t(
            "relay_space_sender",
            DriveRelayPolicy.formatBytesLabel(verdict.neededBytes),
            DriveRelayPolicy.formatBytesLabel(verdict.freeBytes)
        )
        is Verdict.ReceiverDiskFull -> AppI18n.t(
            "relay_space_receiver",
            DriveRelayPolicy.formatBytesLabel(verdict.neededBytes),
            DriveRelayPolicy.formatBytesLabel(verdict.freeBytes)
        )
    }
}
