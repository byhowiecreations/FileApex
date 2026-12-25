package com.fileapex.domain.transfer

import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors

/** What a queue row stores as its last error, and the text shown for it. Rows from older versions hold English sentences. */
internal object QueueErrors {
    const val WAITING_DRIVE_GRANT = "waiting_drive_grant"
    const val USER_CANCELLED = "user_cancelled"
    const val RECEIVER_CANCELLED = "receiver_cancelled"
    private const val WAITING_DRIVE_GRANT_LEGACY = "Waiting for Google Drive grant"

    fun isWaitingDriveGrant(error: String?): Boolean =
        error == WAITING_DRIVE_GRANT || error == WAITING_DRIVE_GRANT_LEGACY

    fun localized(raw: String?): String? = when {
        raw.isNullOrEmpty() -> raw
        isWaitingDriveGrant(raw) -> AppI18n.t("waiting_drive_grant")
        raw == USER_CANCELLED -> AppI18n.t("transfer_cancelled")
        raw == RECEIVER_CANCELLED -> AppI18n.t("send_cancelled_by_receiver")
        raw == "Drive relay did not finish" -> AppI18n.t("drive_relay_did_not_finish")
        raw == "Nothing to send, empty folder or missing files" ||
            raw == "Nothing to send" -> AppI18n.t("nothing_to_send_empty_folder")
        raw == "Nothing to queue" -> AppI18n.t("nothing_to_queue")
        raw == "Send did not finish, retrying" -> AppI18n.t("send_did_not_finish_retrying")
        raw == "Source read failed" || raw.startsWith("Missing local file") -> AppI18n.t("source_read_failed")
        else -> UserFacingErrors.messageForRaw(raw) ?: raw
    }
}
