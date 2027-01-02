package com.fileapex.ui.dropfiles

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fileapex.platform.DesktopTrayStyle
import com.fileapex.ui.DesktopHoverTooltip
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.motion.MotionKind
import com.fileapex.ui.theme.fileApexChromeContentColor
import com.fileapex.ui.theme.fileApexNavSelectedBackgroundColor
import com.fileapex.ui.theme.fileApexNavSelectedIconColor
import com.fileapex.ui.theme.fileApexNavSelectedTextColor
import com.fileapex.ui.theme.fileApexNavUnselectedIconColor
import com.fileapex.ui.theme.fileApexNavUnselectedTextColor

/** Dashed while empty, solid while it holds files, green while files are dragged over the window, filled under the pointer. */
internal enum class DropTileLook { Empty, Holding, Inviting, Receiving }

internal fun dropTileLook(count: Int, dragInWindow: Boolean, dragOver: Boolean): DropTileLook = when {
    dragOver -> DropTileLook.Receiving
    dragInWindow -> DropTileLook.Inviting
    count > 0 -> DropTileLook.Holding
    else -> DropTileLook.Empty
}

private val TileSize = 56.dp
private val TileCorner = 16.dp
private val GreenOnLight = Color(0xFF15803D)

/** The Drop Files button at the bottom of the rail, drawn like the drop area it opens rather than like a page. */
@Composable
internal fun DropFilesTile(
    label: String,
    tooltip: String,
    count: Int,
    look: DropTileLook,
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    labelMaxWidth: Dp? = null
) {
    val fade = FileApexMotion.enter<Color>(MotionKind.Fade, LocalReducedMotion.current)
    val green = if (fileApexChromeContentColor().luminance() > 0.5f) DesktopTrayStyle.Online else GreenOnLight
    val dragging = look == DropTileLook.Inviting || look == DropTileLook.Receiving
    val ink by animateColorAsState(
        when {
            dragging -> green
            isOpen -> fileApexNavSelectedIconColor()
            else -> fileApexNavUnselectedIconColor()
        },
        fade
    )
    val fill by animateColorAsState(
        when {
            look == DropTileLook.Receiving -> green.copy(alpha = 0.24f)
            isOpen -> fileApexNavSelectedBackgroundColor()
            else -> Color.Transparent
        },
        fade
    )
    DesktopHoverTooltip(text = tooltip, modifier = modifier) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(TileCorner))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(TileSize)
                        .clip(RoundedCornerShape(TileCorner))
                        .background(fill)
                        .drawBehind {
                            val width = 2.dp.toPx()
                            drawRoundRect(
                                color = ink,
                                topLeft = Offset(width / 2, width / 2),
                                size = Size(size.width - width, size.height - width),
                                cornerRadius = CornerRadius(TileCorner.toPx() - width / 2),
                                style = Stroke(
                                    width = width,
                                    pathEffect = if (look == DropTileLook.Holding) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                                )
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.MoveToInbox, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
                }
                if (count > 0) {
                    Badge(
                        modifier = Modifier.align(Alignment.TopEnd),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) { Text(if (count > 99) "99+" else count.toString()) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                modifier = if (labelMaxWidth != null) Modifier.widthIn(max = labelMaxWidth) else Modifier,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isOpen) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isOpen) fileApexNavSelectedTextColor() else fileApexNavUnselectedTextColor(),
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}
