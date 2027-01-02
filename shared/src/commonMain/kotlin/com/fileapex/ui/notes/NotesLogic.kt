package com.fileapex.ui.notes

import com.fileapex.data.bulletin.notesAttachmentIsImage
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import com.fileapex.cloud.drive.DriveRelayPolicy
import com.fileapex.data.bulletin.BulletinPostFile
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.PickedLocalFile
import com.fileapex.ui.ExplorerEntryIcons
import com.fileapex.ui.NotesAttachmentTransportState
import com.fileapex.ui.loadNotesAttachmentBitmap
import com.fileapex.ui.predictOutgoingAttachmentCardSize
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch

/** What was chosen waits in the message box until it is sent, so it can get a caption. */
internal fun NotesScope.acceptPickedAttachments(picked: List<PickedLocalFile>) {
    val single = picked.singleOrNull()
    if (single != null) return acceptPickedAttachment(single)
    if (picked.isEmpty() || live.postingFiles) return
    with(live) {
        pendingAttachmentName = null
        pendingAttachmentPath = null
        pendingAttachmentSize = 0L
        pendingFiles = picked
        attachError = null
    }
}

/** Posts the chosen files as one set. They stay in the message box until they are posted, so a refusal loses nothing. */
private fun NotesScope.postPendingFiles(text: String) {
    with(frame) { with(live) {
        if (postingFiles) return
        val files = pendingFiles.map { BulletinPostFile(it.absolutePath, it.displayName) }
        postingFiles = true
        scope.launch {
            cancellableCatching("NotesLogic postPendingFiles") { FileApexServices.noteRepository.sendFiles(files, text) }
                .onSuccess {
                    pendingFiles = emptyList()
                    if (inputContent.trim() == text) inputContent = ""
                }
                .onFailure { attachError = UserFacingErrors.message(it, "failed_send_attachment") }
            postingFiles = false
        }
    } }
}

private fun NotesScope.acceptPickedAttachment(picked: PickedLocalFile) {
    with(frame) { with(live) {
        if (postingFiles) return
        pendingFiles = emptyList()
        pendingAttachmentName = picked.displayName
        pendingAttachmentPath = picked.absolutePath
        pendingAttachmentSize = picked.sizeBytes
        attachError = null
    } }
}

internal suspend fun NotesScope.scrollNotesToLatest() {
    with(frame) { with(live) {
        if (!focusNoteId.isNullOrBlank()) return
        if (visualRows.isEmpty() && !holdingTransportSlot) return
        val divider = visualRows.indexOfFirst { it is com.fileapex.presentation.NotesListRow.NewDivider }
        // Once per visit, to the oldest post that was unread on opening; later arrivals are newer than that spot.
        if (divider >= 0 && !jumpedToNew) {
            jumpedToNew = true
            listState.scrollToItem(divider + if (holdingTransportSlot) 1 else 0)
            listState.scrollBy(-listState.layoutInfo.viewportSize.height * 0.85f)
            return
        }
        listState.scrollToItem(0)
    } }
}

internal fun NotesScope.flushPendingSend(text: String?) {
    with(frame) { with(live) {
        if (text == null) return
        if (pendingFiles.isNotEmpty()) return postPendingFiles(text.trim())
        val name = pendingAttachmentName
        val path = pendingAttachmentPath
        val size = pendingAttachmentSize
        val preview = attachedPreview
        val sourceRect = attachedChipRect
        val overlay = overlayCoords
        if (text.isBlank() && path.isNullOrBlank()) return
        inputContent = ""
        pendingAttachmentName = null
        pendingAttachmentPath = null
        pendingAttachmentSize = 0L
        attachedPreview = null
        val origin = sourceRect
        if (
            !path.isNullOrBlank() &&
            origin != null &&
            origin.width > 4f &&
            origin.height > 4f &&
            overlay != null &&
            pendingTransport == null &&
            (transport == null || transport?.settled == true)
        ) {
            val listWidth = listRect?.width ?: origin.width.coerceAtLeast(280f)
            val caption = text.trim().takeIf { body ->
                body.isNotEmpty() && body != name
            }.orEmpty()
            val (cardW, cardH) = predictOutgoingAttachmentCardSize(
                density = density,
                listWidthPx = listWidth,
                fileName = name.orEmpty(),
                caption = caption,
                includeDriveBadge = DriveRelayPolicy.canSend()
            )
            pendingTransport = PendingNotesTransport(
                sourceRect = origin,
                bitmap = preview,
                isImage = notesAttachmentIsImage(name),
                accent = if (isCustomGlass) Color(0xFF00E676) else accent,
                icon = if (name.isNullOrBlank()) {
                    Icons.AutoMirrored.Filled.InsertDriveFile
                } else {
                    ExplorerEntryIcons.iconForFile(name, "")
                },
                text = text,
                caption = caption,
                path = path,
                name = name,
                size = size,
                cardWidthPx = cardW,
                cardHeightPx = cardH
            )
            departingChipName = name
            departingChipPreview = preview
            return
        }
        scope.launch {
            FileApexServices.noteRepository.sendNote(
                content = text,
                attachmentPath = path,
                attachmentFileName = name,
                attachmentSizeBytes = size
            )
        }
    } }
}

internal fun NotesScope.lockTransportTarget(dest: Rect, pending: PendingNotesTransport) {
    with(frame) { with(live) {
        if (pendingTransport !== pending) return
        if (dest.width < 4f || dest.height < 4f) return
        pendingTransport = null
        val targetNoteId = "msg-" + TimeUtils.now() + "-" + (1000..9999).random()
        val session = NotesAttachmentTransportState(
            sourceRect = pending.sourceRect,
            destRect = dest,
            cardWidthPx = pending.cardWidthPx,
            cardHeightPx = pending.cardHeightPx,
            bitmap = pending.bitmap,
            isImage = pending.isImage,
            accent = pending.accent,
            icon = pending.icon,
            fileName = pending.name.orEmpty(),
            caption = pending.caption,
            attachmentPath = pending.path
        )
        session.assemblingNoteId = targetNoteId
        if (pending.bitmap != null) {
            bubbleThumbs[targetNoteId] = pending.bitmap
        }
        transport = session
        scope.launch(Dispatchers.IO) {
            cancellableCatching("NotesLogic lockTransportTarget") {
                FileApexServices.noteRepository.sendNote(
                    content = pending.text,
                    attachmentPath = pending.path,
                    attachmentFileName = pending.name,
                    attachmentSizeBytes = pending.size,
                    assignedNoteId = targetNoteId
                )
            }.onFailure { error ->
                session.streamDone = true
                session.settled = true
                attachError = UserFacingErrors.message(error, "failed_send_attachment")
            }
        }
    } }
}

internal fun NotesScope.doSendNote(text: String) {
    with(frame) { with(live) {
        if (!FileApexServices.settings.notifications.notesPromptShownFlow.value) {
            pendingNoteToSend = text
            showNotesPermissionPrompt = true
        } else {
            flushPendingSend(text)
        }
    } }
}

internal fun NotesScope.originFromDrop(rootOffset: Offset?): Rect? {
    with(frame) { with(live) {
        val overlay = overlayCoords
        if (overlay != null && rootOffset != null && rootOffset != Offset.Unspecified) {
            val origin = overlay.localToRoot(Offset.Zero)
            val local = Offset(rootOffset.x - origin.x, rootOffset.y - origin.y)
            if (local.x.isFinite() && local.y.isFinite()) {
                return Rect(local.x - 18f, local.y - 18f, local.x + 18f, local.y + 18f)
            }
        }
        val area = listRect
        if (area != null && area.width > 4f) {
            return Rect(
                area.center.x - 18f,
                area.bottom - 40f,
                area.center.x + 18f,
                area.bottom - 4f
            )
        }
        if (overlay != null) {
            val cx = overlay.size.width / 2f
            val cy = overlay.size.height / 2f
            return Rect(cx - 18f, cy - 18f, cx + 18f, cy + 18f)
        }
        return null
    } }
}

internal fun NotesScope.startDroppedAttachment(picked: PickedLocalFile, rootOffset: Offset?) {
    with(frame) { with(live) {
        if (pendingTransport != null || (transport != null && transport?.settled != true)) {
            dropQueue.add(picked)
            return
        }
        val captionText = inputContent.trim()
        if (!FileApexServices.settings.notifications.notesPromptShownFlow.value) {
            pendingAttachmentName = picked.displayName
            pendingAttachmentPath = picked.absolutePath
            pendingAttachmentSize = picked.sizeBytes
            pendingNoteToSend = captionText
            showNotesPermissionPrompt = true
            return
        }
        scope.launch {
            val preview = loadNotesAttachmentBitmap(picked.absolutePath, picked.displayName)
            val origin = originFromDrop(rootOffset) ?: return@launch
            val listWidth = listRect?.width ?: origin.width.coerceAtLeast(280f)
            val caption = captionText.takeIf { body ->
                body.isNotEmpty() && body != picked.displayName
            }.orEmpty()
            val (cardW, cardH) = predictOutgoingAttachmentCardSize(
                density = density,
                listWidthPx = listWidth,
                fileName = picked.displayName,
                caption = caption,
                includeDriveBadge = DriveRelayPolicy.canSend()
            )
            inputContent = ""
            pendingTransport = PendingNotesTransport(
                sourceRect = origin,
                bitmap = preview,
                isImage = notesAttachmentIsImage(picked.displayName),
                accent = if (isCustomGlass) Color(0xFF00E676) else accent,
                icon = ExplorerEntryIcons.iconForFile(picked.displayName, ""),
                text = captionText,
                caption = caption,
                path = picked.absolutePath,
                name = picked.displayName,
                size = picked.sizeBytes,
                cardWidthPx = cardW,
                cardHeightPx = cardH
            )
        }
    } }
}

internal fun NotesScope.handleDroppedPaths(paths: List<String>, rootOffset: Offset?) {
    with(frame) { with(live) {
        val files = paths.mapNotNull { pickedFileFromDroppedPath(it) }
        if (files.isEmpty()) {
            if (paths.isNotEmpty()) {
                attachError = AppI18n.t("notes_drop_file_only")
            }
            return
        }
        if (files.size > 1) {
            acceptPickedAttachments(files)
            if (pendingFiles == files) doSendNote(inputContent.trim())
            return
        }
        if (rootOffset != null) lastDropRootOffset = rootOffset
        dropQueue.addAll(files)
        if (pendingTransport != null || (transport != null && transport?.settled != true)) return
        val next = dropQueue.removeFirstOrNull() ?: return
        startDroppedAttachment(next, lastDropRootOffset)
    } }
}
