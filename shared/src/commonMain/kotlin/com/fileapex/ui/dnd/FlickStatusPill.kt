package com.fileapex.ui.dnd

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

sealed class FlickPillStatus {
    data class Sending(val text: String) : FlickPillStatus()
    data class Sent(val text: String) : FlickPillStatus()
    data class Failed(val text: String) : FlickPillStatus()
}

private val SUCCESS_GREEN = Color(0xFF2ECC71)
private val SENDING_BLUE = Color(0xFF38BDF8)

/** Bottom-anchored confirmation pill that never collides with the explorer toolbar or path bar. */
@Composable
internal fun FlickStatusPill(status: FlickPillStatus, modifier: Modifier = Modifier) {
    val (badgeColor, icon, text) = when (status) {
        is FlickPillStatus.Sending -> Triple(SENDING_BLUE, Icons.Rounded.NorthEast, status.text)
        is FlickPillStatus.Sent -> Triple(SUCCESS_GREEN, Icons.Rounded.Check, status.text)
        is FlickPillStatus.Failed -> Triple(MaterialTheme.colorScheme.error, Icons.Rounded.Close, status.text)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = Color(0xEB151D28),
        contentColor = Color.White,
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(24.dp).background(badgeColor.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
