package com.fileapex.ui.arrival

import com.fileapex.ui.dnd.ChipMotion
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/** Paints the arriving file: its real thumbnail in its own shape, or an extension tile when it has none. A pure function of the pose, so a test can render it without a window. */
object ArrivalChip {
    class Content(val label: String, val thumbnail: BufferedImage?, val count: Int)

    private const val BOX_FACTOR = 1.6
    private const val MAX_BADGE_LENGTH = 4
    private val fallbackTop = Color(0xFF3B5B7A.toInt(), true)
    private val fallbackBottom = Color(0xFF1B2836.toInt(), true)

    /** The square window that holds a card of [side] at any pose: room for the tilt, the largest scale, the stack, the caption and the shadow. */
    fun boxSize(side: Int): Int = (side * BOX_FACTOR).toInt()

    fun label(names: List<String>): String = when {
        names.isEmpty() -> ""
        names.size == 1 -> names.first()
        else -> "${names.size} files"
    }

    fun extensionBadge(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.length - 1) return "FILE"
        return fileName.substring(dot + 1).uppercase().take(MAX_BADGE_LENGTH)
    }

    /** The picture scaled to fit inside a [side] square without changing its shape. */
    fun fitSize(width: Int, height: Int, side: Int): Pair<Int, Int> {
        val scale = side.toDouble() / maxOf(width, height)
        return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
    }

    fun paint(g: Graphics2D, content: Content, pose: ChipMotion.Pose, side: Int) {
        if (pose.alpha <= 0f) return
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, pose.alpha.coerceIn(0f, 1f))
        val half = boxSize(side) / 2.0
        g.translate(half, half)
        g.rotate(Math.toRadians(pose.rotationDeg.toDouble()))
        g.scale(pose.scale.toDouble(), pose.scale.toDouble())
        val picture = content.thumbnail
        val (w, h) = if (picture != null) fitSize(picture.width, picture.height, side) else side to side
        if (content.count > 2) paintBack(g, w, h, side, 7.0, side * 0.045)
        if (content.count > 1) paintBack(g, w, h, side, -5.0, -side * 0.03)
        if (picture != null) paintPicture(g, picture, content.label, w, h, side) else paintTile(g, content.label, side)
    }

    private fun shape(w: Int, h: Int, side: Int) =
        RoundRectangle2D.Double(-w / 2.0, -h / 2.0, w.toDouble(), h.toDouble(), side * 0.12, side * 0.12)

    private fun paintBack(g: Graphics2D, w: Int, h: Int, side: Int, tiltDeg: Double, lift: Double) {
        val saved = g.transform
        g.translate(0.0, -lift)
        g.rotate(Math.toRadians(tiltDeg))
        val outline = shape(w, h, side)
        g.color = Color(0xFF2A3A4C.toInt(), true)
        g.fill(outline)
        g.color = Color(255, 255, 255, 40)
        g.draw(outline)
        g.transform = saved
    }

    private fun paintPicture(g: Graphics2D, picture: BufferedImage, label: String, w: Int, h: Int, side: Int) {
        val outline = shape(w, h, side)
        g.color = Color(0, 0, 0, 80)
        g.fill(RoundRectangle2D.Double(outline.x + 2, outline.y + side * 0.04, outline.width, outline.height, outline.arcWidth, outline.arcHeight))
        val savedClip = g.clip
        g.clip = outline
        g.drawImage(picture, -w / 2, -h / 2, w, h, null)
        g.clip = savedClip
        g.color = Color(255, 255, 255, 90)
        g.draw(outline)
        paintCaption(g, label, side, h / 2 + side * 0.07)
    }

    private fun paintTile(g: Graphics2D, label: String, side: Int) {
        val outline = shape(side, side, side)
        g.color = Color(0, 0, 0, 80)
        g.fill(RoundRectangle2D.Double(outline.x + 2, outline.y + side * 0.04, outline.width, outline.height, outline.arcWidth, outline.arcHeight))
        val savedClip = g.clip
        g.clip = outline
        val top = -side / 2f
        g.paint = GradientPaint(top, top, fallbackTop, top, side / 2f, fallbackBottom)
        g.fillRect(top.toInt(), top.toInt(), side, side)
        g.clip = savedClip
        g.color = Color(255, 255, 255, 90)
        g.draw(outline)
        g.color = Color(255, 255, 255, 235)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, (side * 0.2).toInt())
        val badge = extensionBadge(label)
        val metrics = g.fontMetrics
        g.drawString(badge, -metrics.stringWidth(badge) / 2, metrics.ascent / 2 - side / 20)
        paintCaption(g, label, side, side / 2 + side * 0.07)
    }

    private fun paintCaption(g: Graphics2D, label: String, side: Int, top: Double) {
        g.font = Font(Font.SANS_SERIF, Font.BOLD, (side * 0.075).toInt().coerceAtLeast(9))
        val text = fit(g, label, (side * 1.1).toInt())
        val metrics = g.fontMetrics
        val padX = side * 0.05
        val padY = side * 0.025
        val width = metrics.stringWidth(text) + padX * 2
        val height = metrics.height + padY * 2
        g.color = Color(0, 0, 0, 170)
        g.fill(RoundRectangle2D.Double(-width / 2, top, width, height, height, height))
        g.color = Color.WHITE
        g.drawString(text, (-width / 2 + padX).toFloat(), (top + padY + metrics.ascent).toFloat())
    }

    private fun fit(g: Graphics2D, text: String, maxWidth: Int): String {
        val metrics = g.fontMetrics
        if (metrics.stringWidth(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && metrics.stringWidth(text.substring(0, end) + "...") > maxWidth) end--
        return text.substring(0, end) + "..."
    }
}
