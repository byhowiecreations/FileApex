package com.fileapex.network

import com.fileapex.domain.clipboard.ClipboardRejectedException
import com.fileapex.domain.clipboard.ClipboardRejection
import com.fileapex.network.routes.clipboardFailureResponse
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Test

/** The status a peer sees depends on why a push was refused, never on how an exception message is worded. */
class ClipboardRejectionMappingTest {
    @Test
    fun eachReasonHasItsOwnStatusAndBody() {
        assertEquals(HttpStatusCode.Forbidden to "clipboard_disabled", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.Disabled)))
        assertEquals(HttpStatusCode.Forbidden to "clipboard_sender_unverified", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.SenderUnknown)))
        assertEquals(HttpStatusCode.Forbidden to "clipboard_sender_unverified", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.SenderUnverified)))
        assertEquals(HttpStatusCode.BadRequest to "clipboard_expired", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.Expired)))
        assertEquals(HttpStatusCode.BadRequest to "clipboard_ciphertext_required", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.PayloadMissing)))
        assertEquals(HttpStatusCode.BadRequest to "clipboard_ciphertext_required", clipboardFailureResponse(ClipboardRejectedException(ClipboardRejection.EmptyText)))
    }

    @Test
    fun anUnrelatedErrorThatMentionsACodeIsStillAServerError() {
        assertEquals(
            HttpStatusCode.InternalServerError to "clipboard_failed",
            clipboardFailureResponse(IllegalStateException("decrypt failed after clipboard_disabled was logged"))
        )
    }
}
