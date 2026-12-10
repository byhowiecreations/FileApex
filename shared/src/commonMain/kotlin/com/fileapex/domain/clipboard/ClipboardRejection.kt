package com.fileapex.domain.clipboard

/** Why an inbound clipboard push was refused. The route turns the reason into a status; the wording is for logs only. */
enum class ClipboardRejection(val code: String) {
    Disabled("clipboard_disabled"),
    SenderUnknown("clipboard_sender_unknown"),
    SenderUnverified("clipboard_sender_unverified"),
    Expired("clipboard_expired"),
    PayloadMissing("clipboard_ciphertext_required"),
    EmptyText("empty_text")
}

class ClipboardRejectedException(val reason: ClipboardRejection) : IllegalStateException(reason.code)
