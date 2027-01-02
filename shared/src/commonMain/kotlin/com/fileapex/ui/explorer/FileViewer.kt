package com.fileapex.ui.explorer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fileapex.i18n.stringRes
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.PreviewDownload
import com.fileapex.ui.ExplorerEntryIcons
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptList
import com.fileapex.ui.rememberKeptScroll
import com.fileapex.ui.theme.FileApexMonoStyle
import com.fileapex.ui.transfer.TransferProgressBar

/** What the viewer is showing. */
internal sealed interface ViewerBody {
    data object Loading : ViewerBody
    data object Unsupported : ViewerBody
    data class Image(val bitmap: ImageBitmap) : ViewerBody
    data class Pages(val pages: List<ImageBitmap>) : ViewerBody
    data class Text(val text: String) : ViewerBody
}

/**
 * Full-window file viewer: zoomable images, numbered monospace text, paged PDFs, previous and next file, and the
 * actions for the file. Keyboard: Escape closes, Left and Right change file, plus, minus and 0 zoom an image.
 */
@Composable
internal fun FileViewer(
    name: String,
    sizeText: String,
    position: Pair<Int, Int>?,
    body: ViewerBody,
    canDownload: Boolean,
    download: PreviewDownload?,
    canStartDownload: Boolean,
    onDownload: () -> Unit,
    onClose: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onShare: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null
) {
    val focus = remember { FocusRequester() }
    var zoomCommand by remember { mutableStateOf<ZoomCommand?>(null) }
    var wrap by rememberKept("viewer-wrap") { mutableStateOf(true) }
    var heldArrow by remember { mutableStateOf<Key?>(null) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)
    ) {
        val isDesktop = usesDesktopFileSelection()
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                ),
            contentAlignment = Alignment.Center
        ) {
            val bounds = ModalWindowSizePolicy.resolve(
                availableWidthDp = maxWidth.value,
                availableHeightDp = maxHeight.value,
                isDesktop = isDesktop
            )
            Surface(
                modifier = Modifier
                    .padding(top = bounds.topInsetDp.dp, bottom = 16.dp, start = 12.dp, end = 12.dp)
                    .width(bounds.widthDp.dp)
                    .height(bounds.heightDp.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            if (event.key == heldArrow) heldArrow = null
                            return@onPreviewKeyEvent false
                        }
                        when (event.key) {
                            Key.Escape -> { onClose(); true }
                            // A held key repeats many times a second, which would run past files unseen.
                            Key.DirectionLeft, Key.DirectionRight -> {
                                if (onPrevious == null && onNext == null) return@onPreviewKeyEvent false
                                if (event.key != heldArrow) (if (event.key == Key.DirectionLeft) onPrevious else onNext)?.invoke()
                                heldArrow = event.key
                                true
                            }
                            Key.Plus, Key.Equals, Key.NumPadAdd -> { zoomCommand = ZoomCommand.In; true }
                            Key.Minus, Key.NumPadSubtract -> { zoomCommand = ZoomCommand.Out; true }
                            Key.Zero, Key.NumPad0 -> { zoomCommand = ZoomCommand.Reset; true }
                            else -> false
                        }
                    }
                    .focusRequester(focus)
                    .focusable(),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 16.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                // Again for each file: a clicked arrow takes the focus, and keeps it from the keys once it is switched off.
                LaunchedEffect(name, position) { focus.requestFocus() }
                Column(modifier = Modifier.fillMaxSize()) {
                ViewerBar(
                    name = name,
                    sizeText = sizeText,
                    position = position,
                    showWrap = body is ViewerBody.Text,
                    wrap = wrap,
                    onWrap = { wrap = it },
                    canDownload = canDownload,
                    download = download,
                    canStartDownload = canStartDownload,
                    onDownload = onDownload,
                    onClose = onClose,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onShare = onShare
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ViewerDownloadFeedback(download)
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (body) {
                        ViewerBody.Loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            TextButton(onClick = onClose) { Text(stringRes("cancel")) }
                        }
                        ViewerBody.Unsupported -> Box(
                            modifier = Modifier.fillMaxSize().swipeToChangeFile(onPrevious, onNext),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (onOpen != null) {
                                    Icon(
                                        ExplorerEntryIcons.iconForFile(name, ""),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(72.dp)
                                    )
                                }
                                Text(
                                    text = stringRes("no_preview"),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(24.dp)
                                )
                                if (onOpen != null) FilledTonalButton(onClick = onOpen) { Text(stringRes("open")) }
                            }
                        }
                        is ViewerBody.Image -> ZoomableImage(body.bitmap, name, zoomCommand, onPrevious, onNext) { zoomCommand = null }
                        is ViewerBody.Pages -> PageList(body.pages, name, Modifier.swipeToChangeFile(onPrevious, onNext))
                        is ViewerBody.Text -> NumberedText(body.text, wrap, if (wrap) Modifier.swipeToChangeFile(onPrevious, onNext) else Modifier)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ViewerBar(
    name: String,
    sizeText: String,
    position: Pair<Int, Int>?,
    showWrap: Boolean,
    wrap: Boolean,
    onWrap: (Boolean) -> Unit,
    canDownload: Boolean,
    download: PreviewDownload?,
    canStartDownload: Boolean,
    onDownload: () -> Unit,
    onClose: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onShare: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringRes("close")) }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(sizeText.takeIf { it.isNotBlank() }, position?.let { "${it.first} / ${it.second}" }).joinToString("  •  ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (onShare != null) {
            IconButton(onClick = onShare) { Icon(Icons.Filled.Share, contentDescription = stringRes("share_action")) }
        }
        // Both stay in place at the first and the last file, so the next click does not land on the other one.
        if (onPrevious != null || onNext != null) {
            IconButton(onClick = { onPrevious?.invoke() }, enabled = onPrevious != null) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringRes("viewer_previous"))
            }
            IconButton(onClick = { onNext?.invoke() }, enabled = onNext != null) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringRes("viewer_next"))
            }
        }
        if (showWrap) {
            TextButton(onClick = { onWrap(!wrap) }) { Text(stringRes(if (wrap) "viewer_wrap_off" else "viewer_wrap_on")) }
        }
        if (canDownload) {
            if (download == PreviewDownload.Downloaded) {
                FilledTonalButton(onClick = onDownload, enabled = false, shape = RoundedCornerShape(8.dp)) {
                    Text(stringRes("downloaded"))
                }
            } else {
                TextButton(onClick = onDownload, enabled = canStartDownload) {
                    Text(stringRes(if (download is PreviewDownload.Downloading) "downloading" else "download"))
                }
            }
        }
    }
}

@Composable
private fun ViewerDownloadFeedback(download: PreviewDownload?) {
    when (download) {
        is PreviewDownload.Downloading -> Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val percent = download.percent
            TransferProgressBar(percent?.div(100f), Modifier.weight(1f))
            if (percent != null) {
                Text("$percent%", style = MaterialTheme.typography.labelMedium)
            }
        }
        is PreviewDownload.Failed -> Text(
            download.message,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
        else -> Unit
    }
}

private enum class ZoomCommand { In, Out, Reset }

@Composable
private fun ZoomableImage(
    bitmap: ImageBitmap,
    name: String,
    command: ZoomCommand?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onCommandHandled: () -> Unit
) {
    var scale by rememberKept("viewer-scale", bitmap) { mutableFloatStateOf(1f) }
    var offset by rememberKept("viewer-offset", bitmap) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Size.Zero) }
    fun zoomTo(next: Float) {
        scale = FileViewerLogic.clampScale(next)
        offset = FileViewerLogic.clampOffset(offset, scale, viewport)
    }
    LaunchedEffect(command) {
        when (command) {
            ZoomCommand.In -> zoomTo(scale * 1.25f)
            ZoomCommand.Out -> zoomTo(scale / 1.25f)
            ZoomCommand.Reset -> { scale = 1f; offset = Offset.Zero }
            null -> return@LaunchedEffect
        }
        onCommandHandled()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewport = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(bitmap, onPrevious, onNext) {
                val thresholdPx = 96.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var swipeDragX = 0f
                    var multiTouchSeen = false
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multiTouchSeen = true
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (multiTouchSeen || !FileViewerLogic.canSwipeImage(scale) || zoomChange != 1f) {
                            scale = FileViewerLogic.clampScale(scale * zoomChange)
                            offset = FileViewerLogic.clampOffset(offset + panChange, scale, viewport)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                event.changes.forEach { it.consume() }
                            }
                        } else if (onPrevious != null || onNext != null) {
                            swipeDragX += panChange.x
                            if (panChange.x != 0f) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (!multiTouchSeen && FileViewerLogic.canSwipeImage(scale)) {
                        when (FileViewerLogic.swipe(swipeDragX, thresholdPx)) {
                            FileViewerLogic.Swipe.Previous -> onPrevious?.invoke()
                            FileViewerLogic.Swipe.Next -> onNext?.invoke()
                            null -> Unit
                        }
                    }
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else zoomTo(2.5f)
                })
            }
            .pointerInput(bitmap) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (dy != 0f) zoomTo(scale * if (dy < 0f) 1.1f else 1f / 1.1f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
        )
    }
}

@Composable
private fun PageList(pages: List<ImageBitmap>, name: String, modifier: Modifier) {
    LazyColumn(
        state = rememberKeptList("viewer-pages", pages),
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(pages) { page ->
            Image(
                bitmap = page,
                contentDescription = name,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth()
            )
        }
    }
}

@Composable
private fun NumberedText(text: String, wrap: Boolean, modifier: Modifier) {
    val lines = remember(text) { FileViewerLogic.lines(text) }
    val digits = FileViewerLogic.gutterDigits(lines.size)
    val sideScroll = rememberKeptScroll("viewer-side")
    val lineScroll = rememberKeptList("viewer-lines", text)
    SelectionContainer(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = lineScroll,
            modifier = Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(sideScroll)),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            itemsIndexed(lines) { index, line ->
                Row(modifier = (if (wrap) Modifier.fillMaxWidth() else Modifier).padding(vertical = 1.dp)) {
                    Text(
                        text = (index + 1).toString().padStart(digits),
                        style = FileApexMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.semantics { contentDescription = "" }
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(text = line, style = FileApexMonoStyle, softWrap = wrap)
                }
            }
        }
    }
}

/** Dragging sideways changes to the next or previous file, for content that does not scroll sideways itself. */
private fun Modifier.swipeToChangeFile(onPrevious: (() -> Unit)?, onNext: (() -> Unit)?): Modifier =
    if (onPrevious == null && onNext == null) this else pointerInput(onPrevious, onNext) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                when (FileViewerLogic.swipe(total, thresholdPx = 96.dp.toPx())) {
                    FileViewerLogic.Swipe.Previous -> onPrevious?.invoke()
                    FileViewerLogic.Swipe.Next -> onNext?.invoke()
                    null -> Unit
                }
            },
            onHorizontalDrag = { _, amount -> total += amount }
        )
    }
