package com.fileapex.ui.dnd

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragData
import com.fileapex.util.cancellableCatching

/**
 * The files of a drop, or nothing when the dragged data cannot be read as files. Dropping a page title or a
 * text snippet makes AWT throw while it turns the data into file URIs, and that must refuse the drop, not
 * reach the event thread.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun DragData.FilesList.readFilesOrEmpty(): List<String> =
    cancellableCatching("reading dropped files") { readFiles() }.getOrNull().orEmpty()
