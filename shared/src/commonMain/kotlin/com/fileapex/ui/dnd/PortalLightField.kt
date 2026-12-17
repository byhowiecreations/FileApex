package com.fileapex.ui.dnd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Draws the luminous bezel light-field crescent and staggered concentric ripples anchored at [origin].
 * Uses additive screen blending so the portal reads as real light over both dark and light themes.
 */
@Composable
internal fun PortalLightField(
    origin: Offset,
    glow: Float,
    rippleProgress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clampedGlow = glow.coerceIn(0f, 1f)
    val clampedRipple = rippleProgress.coerceIn(0f, 1f)
    if (clampedGlow <= 0.005f && (clampedRipple <= 0.005f || clampedRipple >= 0.995f)) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val minSide = minOf(size.width, size.height)
        if (clampedGlow > 0.005f) {
            val outerRadius = minSide * (0.28f + 0.16f * clampedGlow)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.72f * clampedGlow),
                        0.28f to accentColor.copy(alpha = 0.52f * clampedGlow),
                        0.68f to accentColor.copy(alpha = 0.16f * clampedGlow),
                        1.0f to Color.Transparent
                    ),
                    center = origin,
                    radius = outerRadius
                ),
                radius = outerRadius,
                center = origin,
                blendMode = BlendMode.Screen
            )
        }

        if (clampedRipple > 0.005f && clampedRipple < 0.995f) {
            drawRippleRing(origin, minSide * 0.44f, clampedRipple, accentColor, strokeWidth = 10f)
            val second = ((clampedRipple - 0.18f) / 0.82f).coerceIn(0f, 1f)
            if (second > 0.005f && second < 0.995f) {
                drawRippleRing(origin, minSide * 0.36f, second, Color.White, strokeWidth = 6f)
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRippleRing(
    origin: Offset,
    maxRadius: Float,
    progress: Float,
    color: Color,
    strokeWidth: Float
) {
    val eased = 1f - (1f - progress) * (1f - progress)
    val radius = (18f + maxRadius * eased).coerceAtLeast(1f)
    val alpha = ((1f - progress) * (1f - progress) * 0.65f).coerceIn(0f, 1f)
    if (alpha <= 0.005f) return
    drawCircle(
        color = color.copy(alpha = alpha),
        radius = radius,
        center = origin,
        style = Stroke(width = strokeWidth * (1.2f - 0.5f * progress)),
        blendMode = BlendMode.Screen
    )
}
