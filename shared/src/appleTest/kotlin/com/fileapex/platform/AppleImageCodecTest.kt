package com.fileapex.platform

import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleImageCodecTest {
    private fun sample(width: Int, height: Int) = Bitmap().also {
        it.allocPixels(ImageInfo.makeS32(width, height, ColorAlphaType.PREMUL))
        it.erase(0xFF3366CC.toInt())
    }.let { Image.makeFromBitmap(it).toComposeImageBitmap() }

    @Test fun pngRoundTripKeepsTheSize() {
        val png = assertNotNull(encodePng(sample(40, 20)))
        val back = assertNotNull(decodeImageBytes(png, 512))
        assertEquals(40, back.width); assertEquals(20, back.height)
    }

    @Test fun aLargeImageIsScaledToTheLongestEdge() {
        val png = assertNotNull(encodePng(sample(400, 200)))
        val back = assertNotNull(decodeImageBytes(png, 100))
        assertEquals(100, back.width); assertEquals(50, back.height)
    }

    @Test fun bytesThatAreNotAnImageGiveNull() {
        assertNull(decodeImageBytes(ByteArray(0), 100))
        assertNull(decodeImageBytes("not an image at all".encodeToByteArray(), 100))
    }

    @Test fun thePreviewEdgeIsAUsableSize() {
        assertTrue(previewMaxEdgePx() in 512..4096)
    }
}
