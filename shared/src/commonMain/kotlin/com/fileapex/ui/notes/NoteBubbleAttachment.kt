package com.fileapex.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.ui.ExplorerEntryIcons

/** The attachment of a post: an image thumbnail when there is one, otherwise a file chip. Tapping opens it. */
@Composable
internal fun NoteBubbleAttachment(
    attachmentName: String,
    thumbnail: ImageBitmap?,
    isCustomGlass: Boolean,
    gesturesEnabled: Boolean,
    textColor: Color,
    subTextColor: Color,
    onCloseAnyReveal: () -> Unit,
    onOpenAttachment: () -> Unit
) {
    Spacer(modifier = Modifier.height(8.dp))
    val open = {
        if (gesturesEnabled) {
            onCloseAnyReveal()
            onOpenAttachment()
        }
    }
    val container = if (isCustomGlass) {
        Color.White.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    if (thumbnail != null) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = container,
            modifier = Modifier.clickable(interactionSource = null, indication = null, enabled = gesturesEnabled, role = Role.Button, onClick = open)
        ) {
            NoteAttachmentThumbnail(thumbnail, attachmentName, textColor)
        }
    } else {
        Surface(onClick = open, enabled = gesturesEnabled, shape = RoundedCornerShape(6.dp), color = container) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = ExplorerEntryIcons.iconForFile(attachmentName, ""),
                    contentDescription = stringRes("open_attachment"),
                    tint = subTextColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = attachmentName,
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
