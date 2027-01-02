package com.fileapex.ui.notes

import com.fileapex.data.bulletin.notesAttachmentIsImage
import com.fileapex.ui.explorer.ContextMenuAnchor
import com.fileapex.data.bulletin.BulletinSenderPolicy
import com.fileapex.ui.explorer.trackContextMenuAnchor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.data.note.NoteChecklistItem
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.i18n.stringRes
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.ui.BulletinBubbleContainer
import com.fileapex.ui.NoteLinkText
import com.fileapex.ui.theme.fileApexAccent
import com.fileapex.util.TimeUtils

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteBubbleItem(
    item: NoteRecord,
    cardBg: Color,
    textColor: Color,
    subTextColor: Color,
    isCustomGlass: Boolean,
    revealed: Boolean,
    highlighted: Boolean = false,
    assembling: Boolean,
    thumbnail: ImageBitmap?,
    setThumbnails: List<ImageBitmap?> = emptyList(),
    isDownloadingAttachment: Boolean = false,
    footerLabel: String? = null,
    gesturesEnabled: Boolean = true,
    style: BulletinBoardStyle = BulletinBoardStyle.DEFAULT,
    onBubblePositioned: (LayoutCoordinates) -> Unit,
    onRevealedChange: (Boolean) -> Unit,
    onCloseAnyReveal: () -> Unit,
    onDeleteClick: () -> Unit,
    onLockClick: () -> Unit,
    checklist: ChecklistActions? = null,
    onOpenAttachment: () -> Unit,
    onOpenSetFile: (Int) -> Unit = {},
    onHashtagClick: ((String) -> Unit)? = null
) {
    val isMine = item.isMine
    val colors = NoteBubbleColors.resolve(style, isMine, isCustomGlass, textColor, subTextColor, fileApexAccent())
    val stamp = TimeUtils.noteListStamp(item.epochMs)
    val text = NoteBubbleText.of(item)
    val density = LocalDensity.current
    val actionWidthPx = with(density) { NoteSwipeRevealPolicy.actionWidth(text.hasCopyable).toPx() }
    val swipe = rememberNoteSwipeReveal(revealed, actionWidthPx)
    val showActions = revealed || swipe.buttonsVisible
    var menuOpen by remember { mutableStateOf(false) }
    val menuAnchor = remember { ContextMenuAnchor() }
    val snackbar = LocalNotesSnackbar.current
    val desktop = usesDesktopFileSelection()
    val copyableText = text.copyable.takeIf { text.hasCopyable }

    Box(modifier = Modifier.fillMaxWidth().trackContextMenuAnchor(menuAnchor)) {
        if (showActions) {
            NoteRevealActions(
                copyableText = copyableText,
                locked = item.attachmentPinned,
                isCustomGlass = isCustomGlass,
                onCloseAnyReveal = onCloseAnyReveal,
                onLockClick = onLockClick,
                onDeleteClick = onDeleteClick,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
        val copyableImagePath = item.attachmentLocalPath.takeIf { desktop && item.setFiles.isEmpty() && notesAttachmentIsImage(text.attachmentName) && !it.isNullOrBlank() }
        NoteContextMenu(
            expanded = menuOpen,
            actions = NoteMenuActions.forNote(text.hasCopyable, item.attachmentPinned, copyableImagePath != null),
            onDismiss = { menuOpen = false },
            anchor = menuAnchor,
            onAction = { runNoteMenuAction(it, text.copyable, copyableImagePath, snackbar, onLockClick, onDeleteClick) }
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = if (assembling) 0f else 1f },
            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
        ) {
            val isPinnedPinStyle = item.attachmentPinned &&
                (style == BulletinBoardStyle.STICKY_NOTE || style == BulletinBoardStyle.TORN_LEDGER)
            Column(
                modifier = Modifier
                    .widthIn(min = 90.dp, max = 380.dp)
                    .wrapContentWidth()
                    .noteSwipeOffset(swipe)
                    .onRightClick(enabled = desktop && gesturesEnabled) { menuOpen = true }
                    .then(
                        when {
                            !gesturesEnabled -> Modifier
                            desktop -> Modifier.noteSwipeDragOverText(swipe, onRevealedChange)
                            else -> Modifier.noteSwipeDrag(swipe, onRevealedChange)
                        }
                    )
            ) {
                BulletinBubbleContainer(
                    style = style,
                    isMine = isMine,
                    cardBg = cardBg,
                    isCustomGlass = isCustomGlass,
                    highlighted = highlighted,
                    isPinned = item.attachmentPinned,
                    modifier = Modifier
                        .onGloballyPositioned(onBubblePositioned)
                        .padding(top = if (isPinnedPinStyle) 8.dp else 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .bubbleTaps(gesturesEnabled, revealed, onRevealedChange, onCloseAnyReveal, copyableText, snackbar)
                            .padding(
                                horizontal = if (style == BulletinBoardStyle.TORN_LEDGER) 14.dp else 12.dp,
                                vertical = if (style == BulletinBoardStyle.TORN_LEDGER) 14.dp else 12.dp
                            )
                    ) {
                        if (!item.driveFileId.isNullOrBlank()) {
                            Surface(shape = RoundedCornerShape(4.dp), color = Color(0x3300E5FF)) {
                                Text(
                                    text = stringRes("drive_sync"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF00E5FF),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                        NoteBubbleSelectableBody(
                            desktop = desktop,
                            hasDriveBadge = !item.driveFileId.isNullOrBlank(),
                            caption = text.caption,
                            isChecklist = item.contentType == com.fileapex.data.bulletin.BulletinContentType.CHECKLIST,
                            checklistItems = item.checklist,
                            checklistActions = checklist,
                            effectiveTextColor = colors.text,
                            effectiveHeaderColor = colors.header,
                            gesturesEnabled = gesturesEnabled,
                            onHashtagClick = onHashtagClick
                        )
                        if (item.setFiles.isNotEmpty()) {
                            NoteSetFan(
                                row = item,
                                thumbnails = setThumbnails,
                                enabled = gesturesEnabled,
                                textColor = colors.text,
                                onOpen = { index -> onCloseAnyReveal(); onOpenSetFile(index) }
                            )
                        } else text.attachmentName?.let { name ->
                            NoteBubbleAttachment(
                                attachmentName = name,
                                thumbnail = thumbnail,
                                isCustomGlass = isCustomGlass,
                                gesturesEnabled = gesturesEnabled,
                                textColor = colors.text,
                                subTextColor = colors.subText,
                                onCloseAnyReveal = onCloseAnyReveal,
                                onOpenAttachment = onOpenAttachment
                            )
                        }
                    }
                }
                val sender = BulletinSenderPolicy.watchName(item.noteId, item.sourceDeviceName)
                    ?: if (isMine) stringRes("this_device") else item.sourceDeviceName
                NoteBubbleFooter(
                    footerText = footerLabel ?: "${stamp.timeLabel} ($sender)",
                    isDownloadingAttachment = isDownloadingAttachment,
                    subTextColor = subTextColor,
                    isCustomGlass = isCustomGlass
                )
            }
        }
    }
}

@Composable
private fun NoteBubbleSelectableBody(
    desktop: Boolean,
    hasDriveBadge: Boolean,
    caption: String?,
    isChecklist: Boolean,
    checklistItems: List<NoteChecklistItem>,
    checklistActions: ChecklistActions?,
    effectiveTextColor: Color,
    effectiveHeaderColor: Color,
    gesturesEnabled: Boolean,
    onHashtagClick: ((String) -> Unit)?
) {
    val content: @Composable () -> Unit = {
        Column {
            if (!caption.isNullOrBlank()) {
                if (hasDriveBadge) Spacer(modifier = Modifier.height(6.dp))
                NoteLinkText(
                    text = caption,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp),
                    color = effectiveTextColor,
                    linkColor = effectiveHeaderColor,
                    onHashtagClick = onHashtagClick
                )
            }
            if (isChecklist) {
                ChecklistLines(checklistItems, checklistActions, effectiveTextColor, effectiveHeaderColor, gesturesEnabled)
            }
        }
    }
    if (desktop) {
        SelectionContainer { content() }
    } else {
        content()
    }
}

@Composable
internal fun NoteRevealAction(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    onClick: () -> Unit
) {
    // The touch target is the full 52 x 56 cell; the circle drawn in it stays 44 dp.
    Box(
        modifier = Modifier.size(width = 52.dp, height = 56.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = CircleShape, color = containerColor, modifier = Modifier.size(44.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
