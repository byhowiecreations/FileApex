package com.fileapex.ui.notes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.fileapex.data.bulletin.BulletinFileSets
import com.fileapex.data.bulletin.notesAttachmentIsImage
import com.fileapex.data.note.NoteRecord
import com.fileapex.i18n.stringRes
import com.fileapex.platform.PickedLocalFile
import com.fileapex.platform.decodeLocalImageFile
import com.fileapex.ui.ExplorerEntryIcons
import com.fileapex.ui.loadNotesAttachmentBitmap
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** How many files of a set its row pictures; the cards lie closer together the more there are. */
internal const val NOTE_SET_SHOWN = 8
private val FAN_START = 2.dp
private const val PEEK_SOURCE_EDGE_PX = 720
private val PEEK_MAX = 320.dp
/** Of the window's height, so the picture always fits above or below its row. */
private const val PEEK_WINDOW_PART = 0.36f

/**
 * Files posted together: the first few spread like a hand of cards, and how many there are. Opens the gallery at the card
 * under the mouse, whose picture is shown large while the mouse is on it.
 */
@Composable
internal fun NoteSetFan(
    row: NoteRecord,
    thumbnails: List<ImageBitmap?>,
    enabled: Boolean,
    textColor: Color,
    onOpen: (Int) -> Unit
) {
    val files = row.setFiles.take(NOTE_SET_SHOWN)
    var underMouse by remember { mutableStateOf<Int?>(null) }
    val sharp = remember(row.noteId) { mutableStateMapOf<Int, ImageBitmap>() }
    LaunchedEffect(underMouse) {
        val index = underMouse ?: return@LaunchedEffect
        val file = files.getOrNull(index)?.takeIf { notesAttachmentIsImage(it.attachmentFileName) } ?: return@LaunchedEffect
        val path = file.attachmentLocalPath
        if (index in sharp || path.isNullOrBlank()) return@LaunchedEffect
        withContext(Dispatchers.IO) { decodeLocalImageFile(path, PEEK_SOURCE_EDGE_PX) }?.let { sharp[index] = it }
    }
    val label = BulletinFileSets.label(row)
    val openLabel = stringRes("open_file_set", label)
    Spacer(modifier = Modifier.height(8.dp))
    Surface(
        shape = RoundedCornerShape(10.dp),
        // From the text colour, so it fits yellow paper as well as dark glass.
        color = textColor.copy(alpha = if (underMouse == null) 0.07f else 0.12f),
        modifier = Modifier
            .semantics { contentDescription = openLabel }
            // No indication: it would be drawn over the pictures and wash them out.
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Button) { onOpen(underMouse ?: 0) }
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileFan(files.map { it.attachmentFileName.orEmpty() }, thumbnails, 72.dp, underMouse, { underMouse = it }) { index ->
                (sharp[index] ?: thumbnails.getOrNull(index))?.let { CardPeek(it, files[index].attachmentFileName.orEmpty()) }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = textColor, maxLines = 1)
        }
    }
}

/** Above the card, or below it when there is more room, so it never lies under the mouse. */
private class PeekPosition(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top >= windowSize.height - anchorBounds.bottom
        return IntOffset(x, if (above) anchorBounds.top - gapPx - popupContentSize.height else anchorBounds.bottom + gapPx)
    }
}

/** The whole picture of one card, large. */
@Composable
private fun CardPeek(picture: ImageBitmap, name: String) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val longest = with(density) { minOf(PEEK_MAX, (window.height * PEEK_WINDOW_PART).toDp(), (window.width * 0.9f).toDp()) }
    val scale = longest / maxOf(picture.width, picture.height)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val grown by animateFloatAsState(if (shown) 1f else 0f, FileApexMotion.press(LocalReducedMotion.current))
    Popup(popupPositionProvider = remember(density) { PeekPosition(with(density) { 14.dp.roundToPx() }) }, properties = PopupProperties(focusable = false)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 12.dp,
            modifier = Modifier.graphicsLayer {
                alpha = grown
                scaleX = 0.85f + 0.15f * grown
                scaleY = scaleX
            }
        ) {
            Column(modifier = Modifier.padding(6.dp)) {
                val width = scale * picture.width
                Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(width, scale * picture.height).clip(RoundedCornerShape(8.dp)))
                Text(
                    name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = width).padding(start = 4.dp, end = 4.dp, top = 4.dp)
                )
            }
        }
    }
}

/**
 * The card the mouse sees on top at [x], where the cards lie at rest: a raised card does not change which one is under the
 * mouse, so moving across goes through all of them in turn.
 */
internal fun fanCardAt(x: Float, card: Float, step: Float, count: Int): Int? =
    if (x < 0f) null else (0 until count).firstOrNull { x < card + step * it }

/** Only a mouse raises cards; a finger has nothing to hover with. */
private fun Modifier.cardUnderMouse(card: Dp, step: Dp, count: Int, onChange: (Int?) -> Unit): Modifier =
    pointerInput(card, count) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull()?.takeIf { it.type == PointerType.Mouse } ?: continue
                when (event.type) {
                    PointerEventType.Exit -> onChange(null)
                    PointerEventType.Enter, PointerEventType.Move -> onChange(fanCardAt(change.position.x - FAN_START.toPx(), card.toPx(), step.toPx(), count))
                }
            }
        }
    }

/** The first file lies on top; each one behind it is turned a little further. The [raised] card comes forward, straight and larger. */
@Composable
private fun FileFan(
    names: List<String>,
    thumbnails: List<ImageBitmap?>,
    card: Dp,
    raised: Int? = null,
    onUnderMouse: ((Int?) -> Unit)? = null,
    peek: @Composable (Int) -> Unit = {}
) {
    val gaps = (names.size - 1).coerceAtLeast(1)
    val step = minOf(card * 0.46f, card * 1.84f / gaps)
    val turn = minOf(7f, 14f / gaps)
    val reducedMotion = LocalReducedMotion.current
    Box(
        modifier = Modifier
            .size(width = card + step * (names.size - 1) + 6.dp, height = card + 10.dp)
            .then(if (onUnderMouse == null) Modifier else Modifier.cardUnderMouse(card, step, names.size, onUnderMouse)),
        contentAlignment = Alignment.CenterStart
    ) {
        if (raised != null && raised < names.size) {
            Box(modifier = Modifier.offset(x = FAN_START + step * raised).size(card)) { peek(raised) }
        }
        for (index in names.indices.reversed()) {
            val lift by animateFloatAsState(if (raised == index) 1f else 0f, FileApexMotion.press(reducedMotion))
            Surface(
                shape = RoundedCornerShape(card * 0.12f),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .zIndex(if (raised == index) 1f else 0f)
                    .offset(x = FAN_START + step * index)
                    .size(card)
                    .graphicsLayer {
                        rotationZ = (turn * index - turn / 2) * (1f - lift)
                        scaleX = 1f + 0.16f * lift
                        scaleY = scaleX
                        translationY = -4.dp.toPx() * lift
                    }
            ) {
                val picture = thumbnails.getOrNull(index)
                if (picture != null) {
                    Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            ExplorerEntryIcons.iconForFile(names[index], ""),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(card * 0.45f)
                        )
                    }
                }
            }
        }
    }
}

/** Several files waiting above the message box to be posted together. */
@Composable
internal fun PendingFilesChip(files: List<PickedLocalFile>, posting: Boolean, textColor: Color, onRemove: () -> Unit) {
    val shown = files.take(NOTE_SET_SHOWN)
    var thumbnails by remember(files) { mutableStateOf<List<ImageBitmap?>>(emptyList()) }
    LaunchedEffect(files) { thumbnails = shown.map { loadNotesAttachmentBitmap(it.absolutePath, it.displayName) } }
    Row(modifier = Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        FileFan(shown.map { it.displayName }, thumbnails, 36.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringRes("attached_name", BulletinFileSets.label(files.map { it.displayName }, files.size)),
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (posting) {
            Spacer(modifier = Modifier.width(10.dp))
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = stringRes("remove"), tint = textColor) }
        }
    }
}
