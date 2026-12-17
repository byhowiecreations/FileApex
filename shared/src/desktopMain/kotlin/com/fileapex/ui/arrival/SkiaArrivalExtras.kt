package com.fileapex.ui.arrival

import com.fileapex.ui.dnd.TransferMotion
import java.awt.image.BufferedImage
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.Image
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Typeface
import kotlin.math.cos
import kotlin.math.sin

/**
 * Additional Skia rendering helpers for Warp Dissolve sparks and Notch Island frosted pill,
 * kept separate from [SkiaArrivalRenderer] to maintain file and function cohesion.
 */
internal object SkiaArrivalExtras {
    private const val SPARK_COUNT = 28

    fun drawHyperdriveTrail(
        canvas: Canvas,
        center: Pt,
        side: Int,
        warpIntensity: Float,
        warpAngleRad: Double
    ) {
        val w = warpIntensity.coerceIn(0f, 1f)
        val save = canvas.save()
        canvas.translate(center.x.toFloat(), center.y.toFloat())
        canvas.rotate(Math.toDegrees(warpAngleRad).toFloat())
        val tailLen = side * (1.2f + 2.6f * w)
        val beamHalfH = side * (0.28f - 0.08f * w)
        Paint().use { p ->
            p.isAntiAlias = true
            p.blendMode = BlendMode.SCREEN
            p.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 14f)
            p.shader = Shader.makeLinearGradient(
                0f, 0f, -tailLen, 0f,
                intArrayOf(
                    argb((220 * w).toInt(), 255, 255, 255),
                    argb((175 * w).toInt(), 56, 189, 248),
                    argb((70 * w).toInt(), 99, 102, 241),
                    0x00000000
                ),
                floatArrayOf(0f, 0.24f, 0.62f, 1f)
            )
            canvas.drawOval(Rect.makeXYWH(-tailLen, -beamHalfH, tailLen * 1.05f, beamHalfH * 2f), p)
        }
        val offsets = floatArrayOf(-side * 0.28f, 0f, side * 0.28f)
        val lengths = floatArrayOf(tailLen * 0.85f, tailLen * 1.15f, tailLen * 0.78f)
        for (i in offsets.indices) {
            Paint().use { streak ->
                streak.isAntiAlias = true
                streak.mode = PaintMode.STROKE
                streak.strokeWidth = if (i == 1) 4.5f else 2.6f
                streak.blendMode = BlendMode.SCREEN
                streak.shader = Shader.makeLinearGradient(
                    0f, offsets[i], -lengths[i], offsets[i],
                    intArrayOf(argb((235 * w).toInt(), 224, 242, 254), argb((130 * w).toInt(), 56, 189, 248), 0x00000000),
                    floatArrayOf(0f, 0.45f, 1f)
                )
                canvas.drawLine(0f, offsets[i], -lengths[i], offsets[i], streak)
            }
        }
        canvas.restoreToCount(save)
    }

    fun drawDissolveSparks(canvas: Canvas, center: Pt, side: Int, dissolveProgress: Float) {
        val d = dissolveProgress.coerceIn(0f, 1f)
        if (d <= 0.01f || d >= 0.995f) return
        val cx = center.x.toFloat()
        val cy = center.y.toFloat()
        val envelope = sin(Math.PI * d).toFloat().coerceIn(0f, 1f)

        for (i in 0 until SPARK_COUNT) {
            val seed = (i * 2654435761L) and 0xFFFFL
            val nx = ((seed % 100L) / 100f) - 0.5f
            val ny = (((seed / 100L) % 100L) / 100f) - 0.5f
            val angle = (i * 2.39996f)
            val drift = side * (0.28f + 0.55f * ((i % 5) / 4f)) * d * d
            val px = cx + nx * side * 0.85f + cos(angle) * drift * 0.7f
            val py = cy + ny * side * 0.75f - drift * 0.95f + sin(angle) * drift * 0.35f
            val radius = (3.2f + (i % 4) * 1.4f) * (1f - 0.55f * d)
            val alpha = ((1f - d * 0.85f) * envelope * 230f).toInt().coerceIn(0, 255)
            if (alpha <= 4) continue

            val color = when (i % 3) {
                0 -> argb(alpha, 255, 255, 255)
                1 -> argb(alpha, 56, 189, 248)
                else -> argb(alpha, 167, 139, 250)
            }
            Paint().use { p ->
                p.isAntiAlias = true
                p.blendMode = BlendMode.SCREEN
                p.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 4.5f)
                p.color = color
                canvas.drawCircle(px, py, radius * 1.6f, p)
            }
            Paint().use { core ->
                core.isAntiAlias = true
                core.blendMode = BlendMode.SCREEN
                core.color = argb((alpha * 0.9f).toInt().coerceIn(0, 255), 255, 255, 255)
                canvas.drawCircle(px, py, radius * 0.65f, core)
            }
        }
    }

    fun renderNotchIsland(
        width: Int,
        height: Int,
        content: ArrivalChip.Content,
        pose: TransferMotion.TransferPose,
        portalOrigin: Pt,
        side: Int,
        senderSubtitle: String?,
        typeface: Typeface?,
        toSkiaImage: (BufferedImage) -> Image?,
        toBufferedImage: (Surface, Int, Int) -> BufferedImage
    ): BufferedImage {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(safeW, safeH)
        try {
            val canvas = surface.canvas
            canvas.clear(0x00000000)
            val expand = pose.islandExpand.coerceIn(0f, 1.05f)
            val alpha = pose.alpha.coerceIn(0f, 1f)
            if (expand <= 0.02f || alpha <= 0.01f) return toBufferedImage(surface, safeW, safeH)

            val ox = portalOrigin.x.toFloat()
            val notchClearance = 36f
            val maxW = (safeW * 0.62f).coerceAtLeast(180f)
            val fullW = (side * 2.15f).coerceIn(minOf(300f, maxW), maxW)
            val fullH = (side * 0.68f).coerceIn(118f, 138f)
            val left = ox - fullW / 2f
            // Slide the full solid card smoothly down from behind the top edge (y = -fullH -> 0) and back up.
            val slideY = -fullH * (1f - expand.coerceIn(0f, 1f))
            val rect = Rect.makeXYWH(left, slideY, fullW, fullH)
            val bottomRadius = 26f
            val rrect = RRect.makeComplexXYWH(
                rect.left, rect.top, rect.width, rect.height,
                floatArrayOf(0f, 0f, 0f, 0f, bottomRadius, bottomRadius, bottomRadius, bottomRadius)
            )

            Paint().use { shadow ->
                shadow.isAntiAlias = true
                shadow.color = argb(145, 0, 0, 0)
                shadow.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 14f)
                canvas.drawRRect(
                    RRect.makeXYWH(rect.left, rect.top + 8f, rect.width, rect.height, bottomRadius),
                    shadow
                )
            }
            // 100% opaque solid dark card so nothing behind ever bleeds or flickers through.
            Paint().use { bg ->
                bg.isAntiAlias = true
                bg.color = 0xFF0B1018.toInt()
                canvas.drawRRect(rrect, bg)
            }
            Paint().use { rim ->
                rim.isAntiAlias = true
                rim.mode = PaintMode.STROKE
                rim.strokeWidth = 1.4f
                rim.shader = Shader.makeLinearGradient(
                    rect.left, rect.top + notchClearance, rect.right, rect.bottom,
                    intArrayOf(argb(115, 255, 255, 255), argb(150, 56, 189, 248), argb(100, 255, 255, 255))
                )
                canvas.drawRRect(rrect, rim)
            }

            val contentTop = rect.top + notchClearance + 6f
            val contentH = (rect.bottom - contentTop - 12f).coerceAtLeast(36f)
            val thumbSize = contentH.coerceIn(44f, 66f)
            val thumbY = contentTop + (contentH - thumbSize) / 2f
            val thumbRect = Rect.makeXYWH(rect.left + 16f, thumbY, thumbSize, thumbSize)
            val thumbRRect = RRect.makeXYWH(thumbRect.left, thumbRect.top, thumbRect.width, thumbRect.height, 14f)
            val clipSave = canvas.save()
            canvas.clipRRect(thumbRRect, true)
            val bmp = content.thumbnail
            if (bmp != null) {
                toSkiaImage(bmp)?.use { img -> canvas.drawImageRect(img, thumbRect) }
            } else {
                Paint().use { tile ->
                    tile.isAntiAlias = true
                    tile.shader = Shader.makeLinearGradient(
                        thumbRect.left, thumbRect.top, thumbRect.right, thumbRect.bottom,
                        intArrayOf(0xFF2D4866.toInt(), 0xFF172434.toInt())
                    )
                    canvas.drawRect(thumbRect, tile)
                }
                val badge = ArrivalChip.extensionBadge(content.label)
                Font(typeface, 14f).use { bf ->
                    val bw = bf.measureTextWidth(badge)
                    Paint().use { bp ->
                        bp.isAntiAlias = true
                        bp.color = 0xFFFFFFFF.toInt()
                        canvas.drawString(badge, thumbRect.left + (thumbSize - bw) / 2f, thumbRect.top + thumbSize * 0.58f, bf, bp)
                    }
                }
            }
            canvas.restoreToCount(clipSave)

            val textLeft = thumbRect.right + 14f
            val maxTextW = (rect.right - 18f - textLeft).coerceAtLeast(32f)
            val textMidY = thumbY + thumbSize / 2f
            Font(typeface, 15.5f).use { mainFont ->
                val title = fitText(mainFont, content.label, maxTextW)
                Paint().use { tp ->
                    tp.isAntiAlias = true
                    tp.color = 0xFFFFFFFF.toInt()
                    val y = if (senderSubtitle.isNullOrBlank()) textMidY + 5f else textMidY - 3f
                    canvas.drawString(title, textLeft, y, mainFont, tp)
                }
            }
            if (!senderSubtitle.isNullOrBlank()) {
                Font(typeface, 12.5f).use { subFont ->
                    val sub = fitText(subFont, senderSubtitle, maxTextW)
                    Paint().use { sp ->
                        sp.isAntiAlias = true
                        sp.color = argb(210, 186, 230, 253)
                        canvas.drawString(sub, textLeft, textMidY + 17f, subFont, sp)
                    }
                }
            }
            return toBufferedImage(surface, safeW, safeH)
        } finally {
            surface.close()
        }
    }

    private fun fitText(font: Font, text: String, maxWidth: Float): String {
        if (font.measureTextWidth(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && font.measureTextWidth(text.substring(0, end) + "...") > maxWidth) end--
        return text.substring(0, end) + "..."
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
