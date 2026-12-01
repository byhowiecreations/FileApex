package com.fileapex.platform

import androidx.compose.ui.graphics.toPixelMap
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopImageDecoderColorTest {

    private fun withLinearGammaChunk(pngBytes: ByteArray): ByteArray {
        // Insert a standard PNG gAMA=100000 (linear gamma 1.0) chunk right after the 8-byte signature + 25-byte IHDR.
        val ihdrEnd = 8 + 4 + 4 + 13 + 4
        val gammaPayload = ByteBuffer.allocate(4).putInt(100_000).array()
        val tag = "gAMA".encodeToByteArray()
        val crc = CRC32().apply {
            update(tag)
            update(gammaPayload)
        }.value.toInt()
        val out = ByteArrayOutputStream(pngBytes.size + 16)
        out.write(pngBytes, 0, ihdrEnd)
        out.write(ByteBuffer.allocate(4).putInt(4).array())
        out.write(tag)
        out.write(gammaPayload)
        out.write(ByteBuffer.allocate(4).putInt(crc).array())
        out.write(pngBytes, ihdrEnd, pngBytes.size - ihdrEnd)
        return out.toByteArray()
    }

    @Test
    fun `decodeLocalImageFile and decodeImageBytes convert linear gamma PNG pixels to bright sRGB`() {
        val buffered = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val graphics = buffered.createGraphics()
        graphics.color = Color(128, 64, 16)
        graphics.fillRect(0, 0, 16, 16)
        graphics.dispose()
        val rawPng = ByteArrayOutputStream().also { ImageIO.write(buffered, "png", it) }.toByteArray()
        val linearPng = withLinearGammaChunk(rawPng)

        val tmp = File.createTempFile("fileapex-linear-color-", ".png")
        try {
            tmp.writeBytes(linearPng)

            val localDecoded = decodeLocalImageFile(tmp.absolutePath, maxEdge = 256)
            assertNotNull("Expected decodeLocalImageFile to decode linear gamma PNG", localDecoded)
            val localPixel = localDecoded!!.toPixelMap()[8, 8]
            assertTrue(
                "Expected gamma-corrected bright sRGB red > 0.65f, got ${localPixel.red}",
                localPixel.red > 0.65f
            )
            assertTrue(
                "Expected gamma-corrected bright sRGB green > 0.45f, got ${localPixel.green}",
                localPixel.green > 0.45f
            )

            val bytesDecoded = decodeImageBytes(linearPng, maxEdge = 256)
            assertNotNull("Expected decodeImageBytes to decode linear gamma PNG", bytesDecoded)
            val bytesPixel = bytesDecoded!!.toPixelMap()[8, 8]
            assertTrue(
                "Expected decodeImageBytes sRGB red > 0.65f, got ${bytesPixel.red}",
                bytesPixel.red > 0.65f
            )
        } finally {
            tmp.delete()
        }
    }
}
