package com.fileapex.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A clicked notification asks for its Bulletin Board post in the main window. The window takes it with [consume]. */
object DesktopOpenNoteRequest {
    private val pending = MutableStateFlow<String?>(null)
    val pendingNoteId: StateFlow<String?> = pending.asStateFlow()

    fun request(noteId: String) { pending.value = noteId }

    fun consume() { pending.value = null }
}
