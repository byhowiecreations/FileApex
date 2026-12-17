package com.fileapex.ui.arrival

import com.fileapex.ui.dnd.TransferMotion
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Matrix44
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
 * Hardware-quality Skia renderer for desktop arrival overlays: Gaussian drop shadows, frosted glass captions,
 * 3D perspective unfold, diagonal specular sheen, and luminous bezel light-field blooms + concentric ripples.
 */
object SkiaArrivalRenderer {
    private val typeface: Typeface? by lazy {
        val mgr = FontMgr.default
        listOf("SF Pro Text", "Helvetica Neue", "Segoe UI", "Inter", "DejaVu Sans", "Arial")
            .firstNotNullOfOrNull { name -> mgr.matchFamilyStyle(name, FontStyle.BOLD) }
            ?: mgr.legacyMakeTypeface("", FontStyle.BOLD)
    }

    fun renderFrame(
        width: Int,
        height: Int,
        content: ArrivalChip.Content,
        pose: TransferMotion.TransferPose,
        cardCenter: Pt,
        portalOrigin: Pt,
        side: Int,
        senderSubtitle: String? = null,
        warpAngleRad: Double = -0.52
    ): BufferedImage {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(safeW, safeH)
        try {
            val canvas = surface.canvas
            canvas.clear(0x00000000)
            drawPortalLightField(canvas, safeW, safeH, portalOrigin, pose.portalGlow, pose.rippleProgress)
            if (pose.warpIntensity > 0.02f) {
                SkiaArrivalExtras.drawHyperdriveTrail(canvas, cardCenter, side, pose.warpIntensity, warpAngleRad)
            }
            if (pose.alpha > 0.004f) {
                drawCard3D(canvas, content, pose, cardCenter, side, senderSubtitle, warpAngleRad)
            }
            if (pose.dissolveProgress > 0.01f) {
                SkiaArrivalExtras.drawDissolveSparks(canvas, cardCenter, side, pose.dissolveProgress)
            }
            return surfaceToBufferedImage(surface, safeW, safeH)
        } finally {
            surface.close()
        }
    }

    fun renderNotchIsland(
        width: Int,
        height: Int,
        content: ArrivalChip.Content,
        pose: TransferMotion.TransferPose,
        portalOrigin: Pt,
        side: Int,
        senderSubtitle: String? = null
    ): BufferedImage = SkiaArrivalExtras.renderNotchIsland(
        width = width,
        height = height,
        content = content,
        pose = pose,
        portalOrigin = portalOrigin,
        side = side,
        senderSubtitle = senderSubtitle,
        typeface = typeface,
        toSkiaImage = ::bufferedImageToSkiaImage,
        toBufferedImage = ::surfaceToBufferedImage
    )

    fun renderIncomingAura(
        width: Int,
        height: Int,
        portalOrigin: Pt,
        intensity: Float
    ): BufferedImage {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(safeW, safeH)
        try {
            val canvas = surface.canvas
            canvas.clear(0x00000000)
            drawPortalLightField(canvas, safeW, safeH, portalOrigin, intensity.coerceIn(0f, 1f), rippleProgress = 0f)
            return surfaceToBufferedImage(surface, safeW, safeH)
        } finally {
            surface.close()
        }
    }

    private fun drawPortalLightField(
        canvas: Canvas,
        width: Int,
        height: Int,
        origin: Pt,
        glow: Float,
        rippleProgress: Float
    ) {
        val g = glow.coerceIn(0f, 1f)
        val r = rippleProgress.coerceIn(0f, 1f)
        val ox = origin.x.toFloat()
        val oy = origin.y.toFloat()
        val minSide = minOf(width, height).toFloat()

        if (g > 0.005f) {
            val radius = (minSide * (0.20f + 0.14f * g)).coerceAtLeast(32f)
            Paint().use { p ->
                p.isAntiAlias = true
                p.blendMode = BlendMode.SCREEN
                p.shader = Shader.makeRadialGradient(
                    ox, oy, radius,
                    intArrayOf(
                        argb((210 * g).toInt(), 255, 255, 255),
                        argb((165 * g).toInt(), 56, 189, 248),
                        argb((60 * g).toInt(), 37, 99, 235),
                        0x00000000
                    ),
                    floatArrayOf(0f, 0.28f, 0.65f, 1f)
                )
                canvas.drawCircle(ox, oy, radius, p)
            }
            // Wide horizontal luminous flare along top notch when portal is near the top bezel
            if (oy < height * 0.15f) {
                val flareW = minSide * (0.34f + 0.22f * g)
                val flareH = (26f + 22f * g)
                Paint().use { p ->
                    p.isAntiAlias = true
                    p.blendMode = BlendMode.SCREEN
                    p.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 18f)
                    p.color = argb((185 * g).toInt(), 186, 230, 253)
                    canvas.drawOval(Rect.makeXYWH(ox - flareW / 2f, oy - flareH * 0.35f, flareW, flareH), p)
                }
            }
        }

        if (r > 0.005f && r < 0.995f) {
            drawRipple(canvas, ox, oy, minSide * 0.42f, r, 56, 189, 248, stroke = 5.5f)
            val second = ((r - 0.16f) / 0.84f).coerceIn(0f, 1f)
            if (second > 0.005f && second < 0.995f) {
                drawRipple(canvas, ox, oy, minSide * 0.34f, second, 224, 242, 254, stroke = 3.5f)
            }
        }
    }

    private fun drawRipple(
        canvas: Canvas,
        ox: Float,
        oy: Float,
        maxRadius: Float,
        progress: Float,
        red: Int,
        green: Int,
        blue: Int,
        stroke: Float
    ) {
        val eased = 1f - (1f - progress) * (1f - progress)
        val radius = 16f + maxRadius * eased
        val alpha = ((1f - progress) * (1f - progress) * 185f).toInt().coerceIn(0, 255)
        if (alpha <= 2) return
        Paint().use { p ->
            p.isAntiAlias = true
            p.mode = PaintMode.STROKE
            p.strokeWidth = stroke * (1.25f - 0.5f * progress)
            p.blendMode = BlendMode.SCREEN
            p.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 3f)
            p.color = argb(alpha, red, green, blue)
            canvas.drawCircle(ox, oy, radius, p)
        }
    }

    private fun drawCard3D(
        canvas: Canvas,
        content: ArrivalChip.Content,
        pose: TransferMotion.TransferPose,
        center: Pt,
        side: Int,
        senderSubtitle: String?,
        warpAngleRad: Double
    ) {
        val alphaByte = (pose.alpha.coerceIn(0f, 1f) * 255f).toInt()
        val layerPaint = Paint().apply { alpha = alphaByte }
        val saveLayer = canvas.saveLayer(null, layerPaint)
        layerPaint.close()
        try {
            canvas.translate(center.x.toFloat(), center.y.toFloat())
            val warp = pose.warpIntensity.coerceIn(0f, 1f)
            if (warp > 0.05f && pose.exitTravel > 0f) {
                val deg = Math.toDegrees(warpAngleRad).toFloat()
                canvas.rotate(deg)
                canvas.scale(1f + 0.36f * warp, 1f - 0.18f * warp)
                canvas.rotate(-deg)
            }
            canvas.concat(perspectiveMatrix(pose.rotXDeg, pose.rotYDeg, pose.rotZDeg))
            canvas.scale(pose.scale, pose.scale)

            val picture = content.thumbnail
            val (w, h) = if (picture != null) ArrivalChip.fitSize(picture.width, picture.height, side) else side to side
            val radius = (side * 0.11f).coerceAtLeast(10f)

            val lagX = if (pose.exitTravel > 0f) (-cos(warpAngleRad) * side * 0.24 * warp).toFloat() else 0f
            val lagY = if (pose.exitTravel > 0f) (-sin(warpAngleRad) * side * 0.24 * warp).toFloat() else 0f
            if (content.count > 2) drawBackCard(canvas, w.toFloat(), h.toFloat(), radius, 7f, side * 0.045f, lagX * 1.7f, lagY * 1.7f)
            if (content.count > 1) drawBackCard(canvas, w.toFloat(), h.toFloat(), radius, -5.5f, -side * 0.03f, lagX, lagY)

            val rect = Rect.makeXYWH(-w / 2f, -h / 2f, w.toFloat(), h.toFloat())
            val rrect = RRect.makeXYWH(rect.left, rect.top, rect.width, rect.height, radius)

            // Soft Gaussian elevation shadow
            Paint().use { shadow ->
                shadow.isAntiAlias = true
                shadow.color = argb(120, 0, 0, 0)
                shadow.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, (side * 0.10f).coerceAtLeast(10f))
                val sRect = RRect.makeXYWH(rect.left, rect.top + side * 0.055f, rect.width, rect.height, radius)
                canvas.drawRRect(sRect, shadow)
            }

            val clipSave = canvas.save()
            canvas.clipRRect(rrect, true)
            if (picture != null) {
                bufferedImageToSkiaImage(picture)?.use { skImg ->
                    canvas.drawImageRect(skImg, rect)
                }
            } else {
                drawExtensionTile(canvas, rect, content.label, side)
            }
            if (pose.sheenProgress in 0.01f..0.99f) {
                drawSpecularSheen(canvas, rect, pose.sheenProgress)
            }
            canvas.restoreToCount(clipSave)

            // Subtle glass rim highlight
            Paint().use { rim ->
                rim.isAntiAlias = true
                rim.mode = PaintMode.STROKE
                rim.strokeWidth = 1.5f
                rim.shader = Shader.makeLinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(argb(160, 255, 255, 255), argb(45, 255, 255, 255), argb(110, 125, 211, 252))
                )
                canvas.drawRRect(rrect, rim)
            }

            drawFrostedCaption(canvas, content.label, senderSubtitle, side, h / 2f + side * 0.08f)
        } finally {
            canvas.restoreToCount(saveLayer)
        }
    }

    private fun drawBackCard(
        canvas: Canvas,
        w: Float,
        h: Float,
        radius: Float,
        tiltDeg: Float,
        lift: Float,
        lagX: Float = 0f,
        lagY: Float = 0f
    ) {
        val save = canvas.save()
        canvas.translate(lagX, -lift + lagY)
        canvas.rotate(tiltDeg)
        val rrect = RRect.makeXYWH(-w / 2f, -h / 2f, w, h, radius)
        Paint().use { fill ->
            fill.isAntiAlias = true
            fill.color = argb(215, 30, 42, 58)
            canvas.drawRRect(rrect, fill)
        }
        Paint().use { rim ->
            rim.isAntiAlias = true
            rim.mode = PaintMode.STROKE
            rim.strokeWidth = 1f
            rim.color = argb(70, 255, 255, 255)
            canvas.drawRRect(rrect, rim)
        }
        canvas.restoreToCount(save)
    }

    private fun drawExtensionTile(canvas: Canvas, rect: Rect, label: String, side: Int) {
        Paint().use { bg ->
            bg.isAntiAlias = true
            bg.shader = Shader.makeLinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(0xFF2D4866.toInt(), 0xFF172434.toInt())
            )
            canvas.drawRect(rect, bg)
        }
        val badge = ArrivalChip.extensionBadge(label)
        Font(typeface, (side * 0.21f).coerceAtLeast(16f)).use { font ->
            val tw = font.measureTextWidth(badge)
            Paint().use { tp ->
                tp.isAntiAlias = true
                tp.color = 0xF2FFFFFF.toInt()
                canvas.drawString(badge, -tw / 2f, font.size * 0.34f, font, tp)
            }
        }
    }

    private fun drawSpecularSheen(canvas: Canvas, rect: Rect, progress: Float) {
        val span = rect.width + rect.height
        val offset = -span * 0.4f + span * 1.4f * progress
        Paint().use { p ->
            p.isAntiAlias = true
            p.blendMode = BlendMode.SCREEN
            p.shader = Shader.makeLinearGradient(
                rect.left + offset - 40f, rect.top,
                rect.left + offset + 40f, rect.bottom,
                intArrayOf(0x00FFFFFF, argb(115, 255, 255, 255), 0x00FFFFFF),
                floatArrayOf(0f, 0.5f, 1f)
            )
            canvas.drawRect(rect, p)
        }
    }

    private fun drawFrostedCaption(
        canvas: Canvas,
        label: String,
        subtitle: String?,
        side: Int,
        top: Float
    ) {
        val textSize = (side * 0.075f).coerceAtLeast(11f)
        val subSize = (textSize * 0.84f).coerceAtLeast(9.5f)
        Font(typeface, textSize).use { mainFont ->
            Font(typeface, subSize).use { subFont ->
                val mainText = ellipsize(mainFont, label, side * 1.15f)
                val subText = subtitle?.takeIf { it.isNotBlank() }?.let { ellipsize(subFont, it, side * 1.1f) }
                val mainW = mainFont.measureTextWidth(mainText)
                val subW = subText?.let { subFont.measureTextWidth(it) } ?: 0f
                val padX = side * 0.075f
                val padY = side * 0.036f
                val pillW = maxOf(mainW, subW) + padX * 2f
                val pillH = if (subText != null) textSize + subSize + padY * 2.5f else textSize + padY * 2.1f
                val pillRect = Rect.makeXYWH(-pillW / 2f, top, pillW, pillH)
                val pillRRect = RRect.makeXYWH(pillRect.left, pillRect.top, pillRect.width, pillRect.height, pillH / 2f)

                Paint().use { shadow ->
                    shadow.isAntiAlias = true
                    shadow.color = argb(95, 0, 0, 0)
                    shadow.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 8f)
                    canvas.drawRRect(RRect.makeXYWH(pillRect.left, pillRect.top + 3f, pillRect.width, pillRect.height, pillH / 2f), shadow)
                }
                Paint().use { bg ->
                    bg.isAntiAlias = true
                    bg.color = argb(205, 16, 23, 33)
                    canvas.drawRRect(pillRRect, bg)
                }
                Paint().use { border ->
                    border.isAntiAlias = true
                    border.mode = PaintMode.STROKE
                    border.strokeWidth = 1f
                    border.color = argb(85, 255, 255, 255)
                    canvas.drawRRect(pillRRect, border)
                }
                Paint().use { tp ->
                    tp.isAntiAlias = true
                    tp.color = 0xFFFFFFFF.toInt()
                    canvas.drawString(mainText, -mainW / 2f, top + padY + textSize * 0.85f, mainFont, tp)
                }
                if (subText != null) {
                    Paint().use { sp ->
                        sp.isAntiAlias = true
                        sp.color = argb(190, 186, 230, 253)
                        canvas.drawString(subText, -subW / 2f, top + padY + textSize + subSize * 1.05f, subFont, sp)
                    }
                }
            }
        }
    }

    private fun ellipsize(font: Font, text: String, maxWidth: Float): String {
        if (font.measureTextWidth(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && font.measureTextWidth(text.substring(0, end) + "...") > maxWidth) end--
        return text.substring(0, end) + "..."
    }

    private fun perspectiveMatrix(rotXDeg: Float, rotYDeg: Float, rotZDeg: Float): Matrix44 {
        val rx = Math.toRadians(rotXDeg.toDouble())
        val ry = Math.toRadians(rotYDeg.toDouble())
        val rz = Math.toRadians(rotZDeg.toDouble())
        val cx = cos(rx).toFloat(); val sx = sin(rx).toFloat()
        val cy = cos(ry).toFloat(); val sy = sin(ry).toFloat()
        val cz = cos(rz).toFloat(); val sz = sin(rz).toFloat()

        val p = Matrix44(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, -1f / 900f, 1f
        )
        val mx = Matrix44(
            1f, 0f, 0f, 0f,
            0f, cx, -sx, 0f,
            0f, sx, cx, 0f,
            0f, 0f, 0f, 1f
        )
        val my = Matrix44(
            cy, 0f, sy, 0f,
            0f, 1f, 0f, 0f,
            -sy, 0f, cy, 0f,
            0f, 0f, 0f, 1f
        )
        val mz = Matrix44(
            cz, -sz, 0f, 0f,
            sz, cz, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        return Matrix44(*mul4(mul4(mul4(p.mat, mx.mat), my.mat), mz.mat))
    }

    private fun mul4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0..3) {
            for (c in 0..3) {
                var sum = 0f
                for (k in 0..3) sum += a[r * 4 + k] * b[k * 4 + c]
                out[r * 4 + c] = sum
            }
        }
        return out
    }

    private fun bufferedImageToSkiaImage(src: BufferedImage): Image? {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getRGB(0, 0, w, h, pixels, 0, w)
        val bytes = ByteArray(w * h * 4)
        var i = 0
        var b = 0
        while (i < pixels.size) {
            val argb = pixels[i++]
            bytes[b++] = (argb and 0xFF).toByte()
            bytes[b++] = ((argb ushr 8) and 0xFF).toByte()
            bytes[b++] = ((argb ushr 16) and 0xFF).toByte()
            bytes[b++] = ((argb ushr 24) and 0xFF).toByte()
        }
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
        return Image.makeRaster(info, bytes, w * 4)
    }

    private fun surfaceToBufferedImage(surface: Surface, w: Int, h: Int): BufferedImage {
        val bmp = Bitmap()
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        bmp.allocPixels(info)
        surface.readPixels(bmp, 0, 0)
        val bytes = bmp.readPixels(info, w * 4, 0, 0) ?: ByteArray(w * h * 4)
        bmp.close()
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE)
        val dst = (out.raster.dataBuffer as DataBufferInt).data
        var idx = 0
        var b = 0
        while (idx < dst.size) {
            val blue = bytes[b++].toInt() and 0xFF
            val green = bytes[b++].toInt() and 0xFF
            val red = bytes[b++].toInt() and 0xFF
            val alpha = bytes[b++].toInt() and 0xFF
            dst[idx++] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
        return out
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
