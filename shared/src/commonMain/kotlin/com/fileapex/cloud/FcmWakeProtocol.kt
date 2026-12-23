package com.fileapex.cloud

/** Silent FCM data payload keys, no notification channel; high-priority data-only wake. */
object FcmWakeProtocol {
    const val TYPE_PRESENCE_WAKE = "presence_wake"
    const val TYPE_DIAGNOSTICS_REQUEST = "diagnostics_request"
    const val TYPE_NOTE_INLINE = "note_inline"
    const val TYPE_NOTE_SYNC = "note_sync"
    const val TYPE_NOTE_DELETE = "note_delete"
    const val TYPE_NOTE_RETRACT = "retract_message"
    const val ACTION_RETRACT_MESSAGE = "RETRACT_MESSAGE"
    const val TYPE_DRIVE_RELAY = "drive_relay"
    const val TYPE_CLIPBOARD_SHARE = "clipboard_share"
    const val TYPE_CLIPBOARD_OPT_IN_REQUEST = "clipboard_opt_in_request"
    /** The receiver tells the sender a pushed clipboard text was applied (sender id and capturedAtEpochMs echoed). */
    const val TYPE_CLIPBOARD_ACK = "clipboard_ack"
    /** A roster device removed the receiver through the relay: the receiver checks its Firebase session at once. */
    const val TYPE_DEVICE_REMOVED = "device_removed"

    const val KEY_TYPE = "type"
    const val KEY_SOURCE_DEVICE_ID = "sourceDeviceId"
    const val KEY_SESSION_ID = "sessionId"
    const val KEY_NOTE_ID = "noteId"
    const val KEY_CONTENT = "content"
    const val KEY_DRIVE_FILE_ID = "driveFileId"
    const val KEY_CHECKSUM = "checksum"
    const val KEY_EPOCH_MS = "epochMs"
    const val KEY_ENTRY_ID = "entryId"
    const val KEY_ATTACHMENT_NAME = "attachmentName"
    const val KEY_ATTACHMENT_SIZE = "attachmentSize"
    const val KEY_ACTION = "action"
    const val KEY_SENDER_PUBLIC_KEY = "senderPublicKey"
    const val KEY_CIPHERTEXT = "ciphertext"
    const val KEY_CAPTURED_AT = "capturedAtEpochMs"
    /** Ciphertext holding the content fields of a Bulletin Board push (see NotePushCrypto). */
    const val KEY_SEALED = "sealed"
    /** The signed Bulletin Board item in an opened push; only ever sent inside [KEY_SEALED]. */
    const val KEY_BULLETIN_ITEM = "bulletinItem"
    const val KEY_SENDER_DEVICE_NAME = "senderDeviceName"

    object Keys {
        const val TYPE = "type"
        const val SOURCE_DEVICE_ID = "sourceDeviceId"
        const val NOTE_ID = "noteId"
        const val CONTENT = "content"
        const val DRIVE_FILE_ID = "driveFileId"
        const val CHECKSUM = "checksum"
        const val EPOCH_MS = "epochMs"
        const val ENTRY_ID = "entryId"
        const val ATTACHMENT_NAME = "attachmentName"
        const val ATTACHMENT_SIZE = "attachmentSize"
        const val ACTION = "action"
        const val SENDER_PUBLIC_KEY = "senderPublicKey"
        const val CIPHERTEXT = "ciphertext"
        const val CAPTURED_AT = "capturedAtEpochMs"
        const val SENDER_DEVICE_NAME = "senderDeviceName"
    }
}
