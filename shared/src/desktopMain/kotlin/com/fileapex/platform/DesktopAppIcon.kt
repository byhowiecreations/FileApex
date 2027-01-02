package com.fileapex.platform

import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import com.fileapex.util.cancellableCatching

/**
 * Loads the same launcher art as Android [composeApp ic_launcher] for desktop tray/window use.
 */
object DesktopAppIcon {
    private const val TRAY_RESOURCE = "/icons/fileapex-tray.png"

    fun loadTrayImage(): Image? =
        cancellableCatching("DesktopAppIcon loadTrayImage") {
            val stream = DesktopAppIcon::class.java.getResourceAsStream(TRAY_RESOURCE)
                ?: return null
            stream.use { input -> ImageIO.read(input) }
        }.getOrNull()

    /** The window icon in every size Windows and Linux show, scaled smoothly; the system's own scaling of one large image is rough. */
    fun loadWindowImages(): List<Image> {
        val art = loadTrayImage() as? BufferedImage ?: return emptyList()
        return WINDOW_SIZES.map { size -> if (size == art.width) art else scaled(art, size) }
    }

    /** Halved step by step: one large step down skips pixels. */
    private fun scaled(art: BufferedImage, size: Int): BufferedImage {
        var current = art
        do {
            val next = maxOf(size, current.width / 2)
            val drawn = BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB)
            val graphics = drawn.createGraphics()
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                graphics.drawImage(current, 0, 0, next, next, null)
            } finally {
                graphics.dispose()
            }
            current = drawn
        } while (current.width > size)
        return current
    }

    private val WINDOW_SIZES = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)
}
