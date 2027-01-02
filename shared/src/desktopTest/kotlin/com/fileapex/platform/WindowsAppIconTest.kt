package com.fileapex.platform

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Windows stretches the nearest size it finds, so the icon has to hold every size it asks for. */
class WindowsAppIconTest {
    private val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)

    @Test
    fun theProgramIconHoldsEverySizeWindowsShows() {
        val bytes = File("../composeApp/icons/FileApex.ico").readBytes()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val found = (0 until header.getShort(4)).map { index ->
            val entry = 6 + index * 16
            val width = (bytes[entry].toInt() and 0xFF).let { if (it == 0) 256 else it }
            assertEquals(32, header.getShort(entry + 6).toInt())
            val length = header.getInt(entry + 8)
            val offset = header.getInt(entry + 12)
            assertTrue(offset + length <= bytes.size)
            if (width == 256) {
                assertEquals(256, ImageIO.read(ByteArrayInputStream(bytes, offset, length)).width)
            } else {
                assertEquals(width, header.getInt(offset + 4))
                assertEquals(width * 2, header.getInt(offset + 8))
            }
            width
        }
        assertEquals(sizes, found.sorted())
    }

    @Test
    fun theWindowOffersTheSameSizes() {
        val images = DesktopAppIcon.loadWindowImages()
        assertEquals(sizes, images.map { it.getWidth(null) }.sorted())
        images.forEach { image ->
            val drawn = image as BufferedImage
            assertEquals(255, drawn.getRGB(drawn.width / 2, drawn.height / 2) ushr 24)
        }
    }
}
