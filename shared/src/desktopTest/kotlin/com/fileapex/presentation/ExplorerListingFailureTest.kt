package com.fileapex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A page that never got a listing must say why instead of calling the folder empty. */
class ExplorerListingFailureTest {
    @Test
    fun aFirstListingThatFailsIsNotAnEmptyFolder() {
        val state = ExplorerUiState(isLoading = true).withListingFailure("cannot open")
        assertEquals("cannot open", state.listingError)
        assertEquals("cannot open", state.errorMessage)
        assertTrue(state.firstListingSettled)
        assertEquals(false, state.isLoading)
    }

    @Test
    fun aLaterFailureLeavesTheShownFolderAsItIs() {
        val state = ExplorerUiState(currentPath = "/r", firstListingSettled = true).withListingFailure("cannot open")
        assertNull("the folder on screen was listed, so only the message is shown", state.listingError)
        assertEquals("cannot open", state.errorMessage)
    }

    @Test
    fun aPinQuestionClosedUnansweredLeavesTheReasonOnThePage() {
        val state = ExplorerUiState(pendingPinUnlock = true, pinUnlockError = "wrong").withPinCancelled("needs a PIN")
        assertEquals("needs a PIN", state.listingError)
        assertNull("closing the question is not an error to announce", state.errorMessage)
        assertEquals(false, state.pendingPinUnlock)
        assertNull(state.pinUnlockError)
    }
}
