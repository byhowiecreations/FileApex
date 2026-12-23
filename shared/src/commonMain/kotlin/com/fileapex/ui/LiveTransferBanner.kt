package com.fileapex.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.traits
import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.i18n.stringRes
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.theme.fileApexAccent
import com.fileapex.ui.transfer.LiveTransferRow
import com.fileapex.ui.transfer.TransferRowDensity
import kotlinx.coroutines.delay

/** True where the transfer banner is shown, so a transfer-start snackbar would only repeat it. */
val LocalShowsTransferBanner = staticCompositionLocalOf { false }

/**
 * Status snackbars that announce a transfer are dropped when the transfer shows its own progress.
 * The short wait lets a transfer that is just starting register as active first.
 */
suspend fun shouldShowStatusSnackbar(progressShownElsewhere: Boolean): Boolean {
    if (!progressShownElsewhere) return true
    delay(STATUS_SNACKBAR_SETTLE_MS)
    return !TransferActivityGuard.isTransferActiveFlow.value
}

private const val STATUS_SNACKBAR_SETTLE_MS = 400L
private const val BANNER_SHRINK_AFTER_MS = 2_000L

/**
 * Single in-app floating transfer banner shared across all themes and shells.
 * Shows the full pill for 2 seconds when a transfer starts, then collapses to a compact
 * corner progress pill with inline Cancel/Pause so the rest of the app stays interactive.
 */
@Composable
fun LiveTransferBanner(
    modifier: Modifier = Modifier,
    onOpenTransferQueue: () -> Unit = {}
) {
    val liveStats by TransferActivityGuard.statsFlow.collectAsState()
    val isTransferActive by TransferActivityGuard.isTransferActiveFlow.collectAsState()
    val pendingItems by FileApexServices.transferQueue.pendingItems.collectAsState(initial = emptyList())
    val activeItem = pendingItems.firstOrNull { it.isSending }
    val showBanner = isTransferActive || liveStats.isActive || activeItem != null
    val reducedMotion = LocalReducedMotion.current
    var minimized by remember { mutableStateOf(false) }

    LaunchedEffect(showBanner) {
        if (!showBanner) {
            minimized = false
            return@LaunchedEffect
        }
        minimized = false
        delay(BANNER_SHRINK_AFTER_MS)
        minimized = true
    }

    AnimatedVisibility(
        visible = showBanner,
        enter = FileApexMotion.slideUpIn(reducedMotion),
        exit = FileApexMotion.slideDownOut(reducedMotion),
        modifier = modifier
    ) {
        val currentTheme = LocalAppTheme.current
        val isCustomGlass = currentTheme.traits.glassNotesSurfaces
        val accentColor = if (isCustomGlass) Color(0xFF00E5FF) else fileApexAccent()
        val surfaceColor = if (isCustomGlass) {
            Color(0xFF0F172A).copy(alpha = 0.92f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
        val borderColor = if (isCustomGlass) {
            accentColor.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        }
        val contentColor = if (isCustomGlass) Color.White else MaterialTheme.colorScheme.onSurface
        val mutedColor = if (isCustomGlass) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = if (minimized) Alignment.CenterEnd else Alignment.Center
        ) {
            AnimatedContent(
                targetState = minimized,
                transitionSpec = { FileApexMotion.swapIn(reducedMotion) togetherWith FileApexMotion.swapOut(reducedMotion) },
                label = "liveTransferBannerMode"
            ) { isMini ->
                if (isMini) {
                    val percent = (liveStats.progress * 100f).toInt().coerceIn(0, 100)
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { minimized = false },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor,
                        border = BorderStroke(1.dp, borderColor),
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 10.dp,
                                end = if (liveStats.cancelable) 4.dp else 12.dp,
                                top = 6.dp,
                                bottom = 6.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (liveStats.totalBytes > 0L) {
                                CircularProgressIndicator(
                                    progress = { liveStats.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.size(18.dp),
                                    color = accentColor,
                                    trackColor = accentColor.copy(alpha = 0.2f),
                                    strokeWidth = 2.5.dp
                                )
                                Text(
                                    text = "$percent%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = contentColor
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = accentColor,
                                    strokeWidth = 2.5.dp
                                )
                            }
                            if (liveStats.cancelable) {
                                val icon = if (liveStats.parksOnCancel) FileApexIcons.Pause else Icons.Filled.Close
                                val labelKey = if (liveStats.parksOnCancel) "transfer_pause" else "cancel"
                                IconButton(
                                    onClick = { TransferActivityGuard.requestUserCancel() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = stringRes(labelKey),
                                        tint = mutedColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenTransferQueue),
                        shape = RoundedCornerShape(18.dp),
                        color = surfaceColor,
                        border = BorderStroke(1.dp, borderColor),
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiveTransferRow(
                                density = TransferRowDensity.Compact,
                                modifier = Modifier.weight(1f),
                                accent = accentColor,
                                textColor = contentColor,
                                mutedColor = mutedColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = stringRes("queued_files"),
                                tint = if (isCustomGlass) Color.White.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
