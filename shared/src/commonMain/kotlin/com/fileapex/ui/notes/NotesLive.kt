package com.fileapex.ui.notes

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import com.fileapex.data.note.NoteRecord
import com.fileapex.platform.PickedLocalFile
import com.fileapex.ui.NotesAttachmentTransportState

internal class NotesLive(openFile: MutableState<String?>) {
    /** The post whose file the gallery shows; null while it is closed. */
    var openFileId by openFile
    var inputContent by mutableStateOf("")
    var noteToDelete by mutableStateOf<NoteRecord?>(null)
    var pendingRemotePurgeDelete by mutableStateOf<NoteRecord?>(null)
    var showNotesPermissionPrompt by mutableStateOf(false)
    var pendingNoteToSend by mutableStateOf<String?>(null)
    var attachError by mutableStateOf<String?>(null)
    var pendingAttachmentName by mutableStateOf<String?>(null)
    var pendingAttachmentPath by mutableStateOf<String?>(null)
    var pendingAttachmentSize by mutableLongStateOf(0L)
    /** Several files chosen together, waiting to be posted as one set. */
    var pendingFiles by mutableStateOf<List<PickedLocalFile>>(emptyList())
    var postingFiles by mutableStateOf(false)
    val hasPendingAttachment get() = !pendingAttachmentPath.isNullOrBlank() || (pendingFiles.isNotEmpty() && !postingFiles)
    var revealedNoteId by mutableStateOf<String?>(null)
    var highlightedNoteId by mutableStateOf<String?>(null)
    var attachedPreview by mutableStateOf<ImageBitmap?>(null)
    var overlayCoords by mutableStateOf<LayoutCoordinates?>(null)
    var attachedChipRect by mutableStateOf<Rect?>(null)
    var listRect by mutableStateOf<Rect?>(null)
    var transport by mutableStateOf<NotesAttachmentTransportState?>(null)
    var pendingTransport by mutableStateOf<PendingNotesTransport?>(null)
    var departingChipName by mutableStateOf<String?>(null)
    var departingChipPreview by mutableStateOf<ImageBitmap?>(null)
    var dropHover by mutableStateOf(false)
    var lastDropRootOffset by mutableStateOf<Offset?>(null)
    val dropQueue = mutableStateListOf<PickedLocalFile>()
    val bubbleThumbs = mutableStateMapOf<String, ImageBitmap?>()
    var filterMenuExpanded by mutableStateOf(false)
    var searchOpen by mutableStateOf(false)
    var searchAreaRect by mutableStateOf<Rect?>(null)
    var searchToggleRect by mutableStateOf<Rect?>(null)
    var showNewChecklist by mutableStateOf(false)
    /** Where each bubble row last sat, so the open swipe's area is known even if nothing moved after it opened. */
    val bubbleRects = HashMap<String, Rect>()
    var jumpedToNew by mutableStateOf(false)
}
