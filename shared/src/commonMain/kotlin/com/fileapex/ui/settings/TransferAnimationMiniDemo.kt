package com.fileapex.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.data.settings.ArrivalStyle
import com.fileapex.ui.dnd.TransferMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.motion.rememberLoopProgress
import kotlin.math.cos
import kotlin.math.sin

private val DEMO_BG_TOP = Color(0xFF0E1724)
private val DEMO_BG_BOTTOM = Color(0xFF17263A)
private val DEMO_CYAN = Color(0xFF38BDF8)
private val DEMO_VIOLET = Color(0xFFA78BFA)

/**
 * Miniature looping monitor demo showing how each [ArrivalStyle] behaves right inside Settings.
 */
@Composable
internal fun TransferAnimationMiniDemo(
    style: ArrivalStyle,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val reduced = LocalReducedMotion.current
    val t = rememberLoopProgress(periodMillis = 2_200, reducedValue = 0.50f, label = "mini-demo-${style.name}")
    val borderColor = if (selected) DEMO_CYAN.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.16f)

    Canvas(
        modifier = modifier
            .size(width = 88.dp, height = 58.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(DEMO_BG_TOP, DEMO_BG_BOTTOM)))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
    ) {
        val notchW = size.width * 0.24f
        val notchH = 4.dp.toPx()
        val notchCenter = Offset(size.width / 2f, notchH * 0.5f)
        drawRoundRect(
            color = Color(0xFF070B12),
            topLeft = Offset((size.width - notchW) / 2f, -2f),
            size = Size(notchW, notchH + 2f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )

        val pose = when (style) {
            ArrivalStyle.DropIn -> TransferMotion.dropInArrival(t, ArrivalEdge.TopNotch, reduced)
            ArrivalStyle.LightField -> TransferMotion.lightFieldArrival(t, ArrivalEdge.TopNotch, reduced)
            ArrivalStyle.WarpDissolve -> TransferMotion.warpDissolveArrival(t, ArrivalEdge.TopNotch, reduced)
            ArrivalStyle.OrbitalSlingshot -> TransferMotion.orbitalSlingshotArrival(t, ArrivalEdge.TopNotch, reduced)
            ArrivalStyle.NotchIsland -> TransferMotion.notchIslandArrival(t, reduced)
            ArrivalStyle.NotchTuck -> TransferMotion.notchTuckArrival(t, ArrivalEdge.RightEdge, reduced)
            ArrivalStyle.Minimal -> TransferMotion.minimalArrival(t, reduced)
        }

        if (style == ArrivalStyle.NotchIsland) {
            drawMiniNotchIsland(notchCenter, pose)
        } else {
            drawMiniCardMotion(style, notchCenter, pose)
        }
    }
}

private fun DrawScope.drawMiniNotchIsland(notchCenter: Offset, pose: TransferMotion.TransferPose) {
    val expand = pose.islandExpand.coerceIn(0f, 1.04f)
    val alpha = pose.alpha.coerceIn(0f, 1f)
    if (expand <= 0.02f || alpha <= 0.01f) return
    val fullW = size.width * 0.68f
    val fullH = 22.dp.toPx()
    val w = fullW * (0.42f + 0.58f * expand)
    val h = 4.dp.toPx() + (fullH - 4.dp.toPx()) * expand
    val top = 0f
    val left = notchCenter.x - w / 2f
    if (pose.portalGlow > 0.05f) {
        drawCircle(
            brush = Brush.radialGradient(listOf(DEMO_CYAN.copy(alpha = 0.45f * pose.portalGlow), Color.Transparent), notchCenter, 24.dp.toPx()),
            radius = 24.dp.toPx(),
            center = notchCenter
        )
    }
    drawRoundRect(
        color = Color(0xFF0C121C).copy(alpha = 0.96f * alpha),
        topLeft = Offset(left, top),
        size = Size(w, h),
        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
    )
    drawRoundRect(
        color = DEMO_CYAN.copy(alpha = 0.65f * alpha),
        topLeft = Offset(left, top),
        size = Size(w, h),
        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )
    if (expand > 0.45f) {
        val contentTop = 6.dp.toPx()
        val thumb = (h - contentTop - 4.dp.toPx()).coerceAtLeast(6.dp.toPx())
        drawRoundRect(
            color = DEMO_CYAN.copy(alpha = 0.9f * alpha),
            topLeft = Offset(left + 4.dp.toPx(), contentTop),
            size = Size(thumb, thumb),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.85f * alpha),
            topLeft = Offset(left + thumb + 7.dp.toPx(), contentTop + thumb * 0.25f),
            size = Size((w - thumb - 14.dp.toPx()).coerceAtLeast(4f), 2.5.dp.toPx()),
            cornerRadius = CornerRadius(2f, 2f)
        )
        drawRoundRect(
            color = DEMO_CYAN.copy(alpha = 0.65f * alpha),
            topLeft = Offset(left + thumb + 7.dp.toPx(), contentTop + thumb * 0.62f),
            size = Size((w - thumb - 22.dp.toPx()).coerceAtLeast(4f), 2.dp.toPx()),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}

private fun DrawScope.drawMiniCardMotion(style: ArrivalStyle, notchCenter: Offset, pose: TransferMotion.TransferPose) {
    val entry = if (style == ArrivalStyle.LightField) {
        Offset(size.width - 3.dp.toPx(), size.height * 0.44f)
    } else {
        notchCenter
    }
    if (pose.portalGlow > 0.04f) {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.7f * pose.portalGlow), DEMO_CYAN.copy(alpha = 0.4f * pose.portalGlow), Color.Transparent),
                entry,
                22.dp.toPx()
            ),
            radius = 22.dp.toPx(),
            center = entry
        )
    }
    if (pose.rippleProgress in 0.02f..0.95f) {
        val r = 6.dp.toPx() + 22.dp.toPx() * pose.rippleProgress
        val a = ((1f - pose.rippleProgress) * 0.55f).coerceIn(0f, 1f)
        drawCircle(color = DEMO_CYAN.copy(alpha = a), radius = r, center = entry, style = Stroke(width = 1.2.dp.toPx()))
    }

    val target = Offset(size.width * 0.50f, size.height * 0.54f)
    val exit = when (style) {
        ArrivalStyle.LightField -> Offset(-14.dp.toPx(), -8.dp.toPx())
        ArrivalStyle.OrbitalSlingshot -> notchCenter
        else -> Offset(size.width + 16.dp.toPx(), -10.dp.toPx())
    }
    val sway = when (style) {
        ArrivalStyle.OrbitalSlingshot -> -22.dp.toPx()
        ArrivalStyle.LightField -> 0f
        else -> 6.dp.toPx()
    }
    val pos = if (pose.exitTravel != 0f) {
        val exitSway = if (style == ArrivalStyle.OrbitalSlingshot) 22.dp.toPx() * pose.arc else 0f
        Offset(target.x + (exit.x - target.x) * pose.exitTravel + exitSway, target.y + (exit.y - target.y) * pose.exitTravel)
    } else {
        Offset(
            entry.x + (target.x - entry.x) * pose.travel + sway * pose.arc,
            entry.y + (target.y - entry.y) * pose.travel
        )
    }

    if (pose.warpIntensity > 0.05f && pose.exitTravel > 0f) {
        val tail = Offset(pos.x - (exit.x - target.x) * 0.38f * pose.warpIntensity, pos.y - (exit.y - target.y) * 0.38f * pose.warpIntensity)
        drawLine(
            brush = Brush.linearGradient(listOf(DEMO_CYAN.copy(alpha = 0.9f * pose.warpIntensity), Color.Transparent), start = pos, end = tail),
            start = pos,
            end = tail,
            strokeWidth = 4.dp.toPx()
        )
    }

    if (pose.alpha > 0.02f) {
        val cw = 20.dp.toPx() * pose.scale
        val ch = 14.dp.toPx() * pose.scale
        rotate(degrees = pose.rotZDeg, pivot = pos) {
            drawRoundRect(
                brush = Brush.linearGradient(listOf(DEMO_CYAN.copy(alpha = 0.95f * pose.alpha), Color(0xFF3B82F6).copy(alpha = 0.95f * pose.alpha))),
                topLeft = Offset(pos.x - cw / 2f, pos.y - ch / 2f),
                size = Size(cw, ch),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.6f * pose.alpha),
                topLeft = Offset(pos.x - cw / 2f, pos.y - ch / 2f),
                size = Size(cw, ch),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 0.8.dp.toPx())
            )
        }
    }

    if (pose.dissolveProgress > 0.02f) {
        val d = pose.dissolveProgress
        for (i in 0 until 10) {
            val angle = i * 0.628f
            val dist = 14.dp.toPx() * d
            val sx = pos.x + cos(angle) * dist * 0.9f
            val sy = pos.y - dist * 0.85f + sin(angle) * dist * 0.4f
            val sa = ((1f - d) * 0.9f).coerceIn(0f, 1f)
            drawCircle(
                color = (if (i % 2 == 0) DEMO_CYAN else DEMO_VIOLET).copy(alpha = sa),
                radius = 1.6.dp.toPx() * (1f - 0.4f * d),
                center = Offset(sx, sy)
            )
        }
    }
}
