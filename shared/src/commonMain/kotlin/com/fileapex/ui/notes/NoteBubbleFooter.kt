package com.fileapex.ui.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.ui.theme.fileApexAccent

/** Time and sender under a bubble, plus a small progress marker while its attachment downloads. */
@Composable
internal fun NoteBubbleFooter(footerText: String, isDownloadingAttachment: Boolean, subTextColor: Color, isCustomGlass: Boolean) {
    if (footerText.isEmpty() && !isDownloadingAttachment) return
    Row(
        modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (footerText.isNotEmpty()) {
            Text(text = footerText, style = MaterialTheme.typography.labelSmall, color = subTextColor)
        }
        if (isDownloadingAttachment) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
                color = if (isCustomGlass) Color(0xFF00E676) else fileApexAccent()
            )
            Text(text = stringRes("downloading"), style = MaterialTheme.typography.labelSmall, color = subTextColor)
        }
    }
}
