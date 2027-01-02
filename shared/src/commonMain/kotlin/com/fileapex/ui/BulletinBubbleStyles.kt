package com.fileapex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.fileapex.ui.theme.fileApexAccent
import com.fileapex.ui.theme.FluxGlassPalette

@Composable
internal fun DefaultBubble(
    isMine: Boolean,
    cardBg: Color,
    isCustomGlass: Boolean,
    highlighted: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = if (isMine) {
        RoundedCornerShape(16.dp, 16.dp, 2.dp, 16.dp)
    } else {
        RoundedCornerShape(16.dp, 16.dp, 16.dp, 2.dp)
    }
    val bg = if (isMine) {
        if (isCustomGlass) FluxGlassPalette.accentFill else fileApexAccent().copy(alpha = 0.20f)
    } else {
        if (isCustomGlass) FluxGlassPalette.notesCard else cardBg
    }

    val borderColor = when {
        highlighted -> if (isCustomGlass) FluxGlassPalette.cyan else fileApexAccent()
        isCustomGlass -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val borderWidth = if (highlighted) 2.dp else 1.dp

    Box(
        modifier = Modifier
            .shadow(elevation = 2.dp, shape = shape)
            .clip(shape)
            .background(bg)
            .drawBehind {
                val strokePx = borderWidth.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(16.dp.toPx() - inset),
                    style = Stroke(width = strokePx)
                )
            }
    ) {
        content()
    }
}

@Composable
internal fun IosModernBubble(
    isMine: Boolean,
    isCustomGlass: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = iosBubbleShape(isMine, LocalDensity.current.density)
    val bgBrush = if (isMine) {
        // Smooth cool-blue gradient derived from logo apex center swatch (#3FB5D8)
        Brush.verticalGradient(listOf(IosModernCyanTop, IosModernApexBlue, IosModernBlueBottom))
    } else {
        Brush.verticalGradient(
            if (isCustomGlass) listOf(FluxGlassPalette.bulletinTop, FluxGlassPalette.bulletinBottom)
            else listOf(Color(0xFF323236), Color(0xFF242427))
        )
    }

    Box(
        modifier = Modifier
            .shadow(elevation = 2.dp, shape = shape)
            .clip(shape)
            .background(bgBrush)
            .drawBehind {
                // Inner subtle specular highlight along top edge
                drawLine(
                    color = Color.White.copy(alpha = if (isMine) 0.35f else 0.12f),
                    start = Offset(14.dp.toPx(), 1f),
                    end = Offset(size.width - 14.dp.toPx(), 1f),
                    strokeWidth = 1.dp.toPx()
                )
            }
    ) {
        Box(
            modifier = Modifier.padding(
                start = if (!isMine) 8.dp else 0.dp,
                end = if (isMine) 8.dp else 0.dp
            )
        ) {
            content()
        }
    }
}

@Composable
internal fun MaterialYouBubble(
    isMine: Boolean,
    highlighted: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = if (isMine) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
    }
    val bg = if (isMine) {
        BrandCoolBlue.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }

    Box(
        modifier = Modifier
            .shadow(1.dp, shape)
            .clip(shape)
            .background(bg)
            .drawBehind {
                if (highlighted) {
                    drawRoundRect(
                        color = BrandCoolBlue,
                        cornerRadius = CornerRadius(20.dp.toPx()),
                        style = Stroke(2.dp.toPx())
                    )
                }
            }
    ) {
        content()
    }
}

@Composable
internal fun AeroGlassBubble(content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val glassBrush = Brush.verticalGradient(
        listOf(
            Color(0x40FFFFFF),
            Color(0x33A0B2C5),
            Color(0x24A0B2C5)
        )
    )

    Box(
        modifier = Modifier
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.5f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(shape)
            .background(glassBrush)
            .drawBehind {
                val strokePx = 1.dp.toPx()
                val inset = strokePx / 2f
                val rPx = 18.dp.toPx() - inset

                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(rPx),
                    style = Stroke(width = strokePx)
                )

                drawLine(
                    color = Color.White.copy(alpha = 0.5f),
                    start = Offset(14.dp.toPx(), 1f),
                    end = Offset(size.width - 14.dp.toPx(), 1f),
                    strokeWidth = 1.dp.toPx()
                )

                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.70f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.15f, 1.5f),
                    end = Offset(size.width * 0.85f, 1.5f),
                    strokeWidth = 1.5.dp.toPx()
                )

                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        startY = 1f,
                        endY = 16.dp.toPx()
                    ),
                    topLeft = Offset(10.dp.toPx(), 1f),
                    size = Size(size.width - 20.dp.toPx(), 15.dp.toPx())
                )
            }
    ) {
        content()
    }
}

@Composable
internal fun TornLedgerBubble(
    isMine: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = tornLedgerShape()
    val paperBg = if (isMine) TornPaperMine else TornPaperOffWhite

    Box(
        modifier = Modifier
            .shadow(elevation = 2.dp, shape = shape)
            .clip(shape)
            .background(paperBg)
            .drawBehind {
                // Very clear visible horizontal ruled ledger lines
                val lineGap = 19.dp.toPx()
                var y = 18.dp.toPx()
                val lineColor = TornLedgerGridStroke
                while (y < size.height - 8.dp.toPx()) {
                    drawLine(
                        color = lineColor,
                        start = Offset(4.dp.toPx(), y),
                        end = Offset(size.width - 4.dp.toPx(), y),
                        strokeWidth = 1.dp.toPx()
                    )
                    y += lineGap
                }
                // Vertical ledger margin and currency column lines
                val marginX = 26.dp.toPx()
                drawLine(
                    color = Color(0x38D32F2F),
                    start = Offset(marginX, 3.dp.toPx()),
                    end = Offset(marginX, size.height - 3.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
                val rightColX = (size.width - 30.dp.toPx()).coerceAtLeast(marginX + 24.dp.toPx())
                if (size.width > 130.dp.toPx()) {
                    drawLine(
                        color = Color(0x283B5998),
                        start = Offset(rightColX, 3.dp.toPx()),
                        end = Offset(rightColX, size.height - 3.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
    ) {
        content()
    }
}

@Composable
internal fun StickyNoteBubble(
    isMine: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(3.dp, 3.dp, 12.dp, 3.dp)
    val noteBg = if (isMine) StickyNoteYellowMine else StickyNoteYellow

    Box(
        modifier = Modifier
            .shadow(elevation = 3.dp, shape = shape)
            .clip(shape)
            .background(noteBg)
            .drawBehind {
                // Soft curved shadow underneath bottom-right corner curl
                val curlSize = 18.dp.toPx()
                val curlPath = Path().apply {
                    moveTo(size.width - curlSize, size.height)
                    quadraticTo(
                        size.width - curlSize * 0.4f, size.height - curlSize * 0.4f,
                        size.width, size.height - curlSize
                    )
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(curlPath, Color(0x30000000))

                // Curled ear flap
                val earPath = Path().apply {
                    moveTo(size.width - curlSize, size.height)
                    quadraticTo(
                        size.width - curlSize * 0.3f, size.height - curlSize * 0.7f,
                        size.width, size.height - curlSize
                    )
                    lineTo(size.width - curlSize, size.height - curlSize)
                    close()
                }
                drawPath(earPath, Color(0x18FFFFFF))
            }
    ) {
        content()
    }
}
