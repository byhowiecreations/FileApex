package com.fileapex.cloud.drive

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.data.settings.DriveRelayMaxMb
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.DriveRelayNotifier
import com.fileapex.util.cancellableCatching
import kotlin.random.Random

object DriveRelayPolicy {
    const val PURGE_AFTER_MS: Long = 72L * 60L * 60L * 1000L
    /** Background log.md ETag poll, 15 minutes keeps Drive well under rate limits. */
    const val LEDGER_POLL_INTERVAL_MS: Long = 15L * 60L * 1000L
    /** Desktop only, and only while on AC power: an unchanged ledger is one tiny conditional request. */
    const val LEDGER_POLL_INTERVAL_AC_MS: Long = 2L * 60L * 1000L
    const val RECEIVE_RETRIES: Int = 2

    fun receiveRetryDelayMs(): Long = 3_000L + Random.nextLong(15_001L)

    fun relayMaxMb(): DriveRelayMaxMb = FileApexServices.settings.driveRelay.maxMb.value

    fun encryptionEnabled(): Boolean = FileApexServices.settings.driveRelay.encryptionEnabled.value

    fun relayMaxBytes(): Long = relayMaxMb().bytes

    fun relayLimitLabel(): String = relayMaxMb().label

    fun formatBytesLabel(bytes: Long): String {
        val mib = 1024L * 1024L
        val unit = if (bytes >= 1024L * mib) 1024L * mib else mib
        val suffix = if (unit == mib) "MB" else "GB"
        val whole = bytes / unit
        val remainder = bytes % unit
        if (remainder == 0L) return "$whole $suffix"
        val tenths = ((remainder * 10) / unit).coerceAtLeast(1L)
        return "$whole.$tenths $suffix"
    }

    fun payloadExceedsRelayLimit(sizeBytes: Long): Boolean = relayMaxMb().exceeds(sizeBytes)

    fun payloadExceedsRelayLimit(sizeBytesList: List<Long>): Boolean = relayMaxMb().exceeds(sizeBytesList)

    fun relayLimitExceededMessage(sizeBytes: Long): String =
        AppI18n.t("drive_relay_limit_file", formatBytesLabel(sizeBytes), relayLimitLabel())

    fun relayLimitExceededMessage(sizeBytesList: List<Long>): String {
        val sizes = sizeBytesList.map { it.coerceAtLeast(0L) }
        val total = sizes.sum()
        if (sizes.size <= 1) return relayLimitExceededMessage(total)
        return AppI18n.t("drive_relay_limit_group", formatBytesLabel(total), relayLimitLabel())
    }

    fun isRelayEnabled(): Boolean {
        val settings = FileApexServices.settings
        if (!settings.googleAccount.linked.value) return false
        if (!GoogleDriveAuth.hasGrant()) return false
        if (settings.driveRelay.enabled.value) return true
        // Desktop is never "on cellular" but still originates Drive + FCM to phones that are.
        return currentPlatformLabel() != "Android"
    }

    /**
     * Re-verify a stored Drive grant before an off-LAN send so a Mac on Wi-Fi does not
     * fall through to the LAN queue after the destination is already known to be on cellular.
     */
    suspend fun ensureReadyForSend(): Boolean {
        val settings = FileApexServices.settings
        if (currentPlatformLabel() != "Android" &&
            settings.googleAccount.linked.value &&
            GoogleDriveAuth.hasGrant()
        ) {
            if (!settings.driveRelay.enabled.value) {
                settings.driveRelay.setEnabled(true)
            }
            return true
        }
        if (isRelayEnabled()) return true
        if (!settings.googleAccount.linked.value) {
            driveLog("relay send blocked - Google Account not linked")
            return false
        }
        if (GoogleDriveAuth.hasStoredAccess() && !GoogleDriveAuth.hasGrant()) {
            cancellableCatching {
                GoogleDriveClient.verifyRelayAccess()
                GoogleDriveAuth.markAccessVerified()
                if (!settings.driveRelay.enabled.value) {
                    settings.driveRelay.setEnabled(true)
                }
                DriveRelayNotifier.onDriveEnabledAndGranted()
            }.onFailure { error ->
                driveLogError("send-time Drive grant probe failed", error)
            }
        }
        val ready = isRelayEnabled()
        if (!ready) {
            driveLog(
                "relay send blocked - cellular=${settings.cellular.enabled.value} " +
                    "drive=${settings.driveRelay.enabled.value} " +
                    "grant=${GoogleDriveAuth.hasGrant()} platform=${currentPlatformLabel()}"
            )
        }
        return ready
    }

    fun canSend(): Boolean = isRelayEnabled()

    fun canReceive(): Boolean = isRelayEnabled()

    fun needsSendPrompt(): Boolean = false

    fun needsReceivePrompt(): Boolean = false
}

