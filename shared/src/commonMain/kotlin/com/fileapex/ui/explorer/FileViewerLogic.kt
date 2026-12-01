package com.fileapex.ui.explorer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.fileapex.domain.model.RemoteFileItem

/** The parts of the file viewer that are plain arithmetic and list handling. */
internal object FileViewerLogic {
    const val MAX_SCALE = 8f

    data class Neighbours(val previous: RemoteFileItem?, val next: RemoteFileItem?)

    private fun files(list: List<RemoteFileItem>) = list.filter { !it.isDirectory }

    /** The files before and after [current] in [list], skipping folders. */
    fun neighbours(list: List<RemoteFileItem>, current: RemoteFileItem): Neighbours {
        val files = files(list)
        val index = files.indexOfFirst { it.absolutePath == current.absolutePath }
        if (index < 0) return Neighbours(null, null)
        return Neighbours(files.getOrNull(index - 1), files.getOrNull(index + 1))
    }

    /** One based position of [current] among the files, and how many files there are; null when it is not listed. */
    fun position(list: List<RemoteFileItem>, current: RemoteFileItem): Pair<Int, Int>? {
        val files = files(list)
        val index = files.indexOfFirst { it.absolutePath == current.absolutePath }
        return if (index < 0) null else (index + 1) to files.size
    }

    enum class Swipe { Previous, Next }

    /** Dragging the content right goes to the previous file and left to the next; a short drag does nothing. */
    fun swipe(totalDragPx: Float, thresholdPx: Float): Swipe? = when {
        totalDragPx >= thresholdPx -> Swipe.Previous
        totalDragPx <= -thresholdPx -> Swipe.Next
        else -> null
    }

    fun clampScale(scale: Float): Float = scale.coerceIn(1f, MAX_SCALE)

    fun canSwipeImage(scale: Float): Boolean = scale <= 1.01f

    /** Keeps a zoomed image covering the viewport: it can move only by the size it gained from zooming. */
    fun clampOffset(offset: Offset, scale: Float, viewport: Size): Offset {
        if (scale <= 1f) return Offset.Zero
        val maxX = viewport.width * (scale - 1f) / 2f
        val maxY = viewport.height * (scale - 1f) / 2f
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    /** Splits on any line ending; a final newline does not add an empty line. */
    fun lines(text: String): List<String> {
        if (text.isEmpty()) return listOf("")
        val parts = text.split("\r\n", "\n", "\r")
        return if (parts.size > 1 && parts.last().isEmpty()) parts.dropLast(1) else parts
    }

    fun gutterDigits(lineCount: Int): Int = lineCount.coerceAtLeast(1).toString().length
}

internal data class ModalWindowBounds(val widthDp: Float, val heightDp: Float, val topInsetDp: Float)

internal object ModalWindowSizePolicy {
    fun resolve(availableWidthDp: Float, availableHeightDp: Float, isDesktop: Boolean): ModalWindowBounds {
        val topInset = if (isDesktop) 36f else 16f
        val horizontalMargin = if (isDesktop) 48f else 18f
        val bottomInset = if (isDesktop) 24f else 16f
        val usableWidth = (availableWidthDp - horizontalMargin).coerceAtLeast(280f)
        val usableHeight = (availableHeightDp - topInset - bottomInset).coerceAtLeast(280f)
        val wideOrDesktop = isDesktop || availableWidthDp >= 700f
        val width = if (wideOrDesktop) {
            (availableWidthDp * 0.82f).coerceAtMost(880f).coerceAtMost(usableWidth)
        } else {
            (availableWidthDp * 0.95f).coerceAtMost(usableWidth)
        }
        val height = if (wideOrDesktop) {
            (availableHeightDp * 0.82f).coerceAtMost(680f).coerceAtMost(usableHeight)
        } else {
            (availableHeightDp * 0.88f).coerceAtMost(usableHeight)
        }
        return ModalWindowBounds(widthDp = width, heightDp = height, topInsetDp = topInset)
    }
}
