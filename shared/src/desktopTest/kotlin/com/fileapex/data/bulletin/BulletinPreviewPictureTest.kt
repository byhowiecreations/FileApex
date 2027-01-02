package com.fileapex.data.bulletin

import com.fileapex.data.files.TestPhotos
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.ui.loadNotesInlinePreviewBitmap
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The small picture a post carries looks like the photo: upright, in its colours, and sharp enough for its card. */
class BulletinPreviewPictureTest {
    private val dir = Files.createTempDirectory("fileapex-preview").toFile()

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun jpeg(image: BufferedImage) = ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()

    private fun segment(marker: Int, body: ByteArray) =
        byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body

    private fun photo(image: BufferedImage, vararg segments: ByteArray): File {
        val plain = jpeg(image)
        val bytes = segments.fold(plain.copyOf(2)) { all, next -> all + next } + plain.copyOfRange(2, plain.size)
        return File(dir, "photo.jpg").apply { writeBytes(bytes) }
    }

    private fun preview(file: File): BufferedImage =
        ImageIO.read(Base64.getDecoder().decode(checkNotNull(BulletinMediaHelper.buildImagePreviewBase64(file.path))).inputStream())

    @Test
    fun aPhotoTakenUprightIsUprightInThePreview() {
        val sideways = BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { color = Color.RED; fillRect(0, 0, 400, 600); color = Color.BLUE; fillRect(400, 0, 400, 600); dispose() }
        }
        val preview = preview(photo(sideways, segment(0xE1, TestPhotos.exif(6))))
        assertEquals(240 to 320, preview.width to preview.height)
        val top = Color(preview.getRGB(120, 60))
        val bottom = Color(preview.getRGB(120, 260))
        assertTrue("top $top bottom $bottom", top.red > 200 && top.blue < 60 && bottom.blue > 200 && bottom.red < 60)
    }

    @Test
    fun aWideColourPhotoKeepsItsColours() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val profile = File("/System/Library/ColorSync/Profiles/Display P3.icc").readBytes()
        val image = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { color = Color(200, 80, 60); fillRect(0, 0, 400, 300); dispose() }
        }
        val preview = Color(preview(photo(image, segment(0xE2, "ICC_PROFILE\u0000".toByteArray() + byteArrayOf(1, 1) + profile))).getRGB(100, 100))
        // Display P3 (200, 80, 60) is sRGB (215, 73, 50).
        assertTrue("$preview", preview.red in 210..221 && preview.green in 66..80 && preview.blue in 42..58)
    }

    @Test
    fun theThumbnailIsNotSmallerThanTheCardItFills() = runBlocking {
        val encoded = BulletinMediaHelper.buildImagePreviewBase64(photo(BufferedImage(1600, 1200, BufferedImage.TYPE_INT_RGB)).path)
        val thumb = checkNotNull(loadNotesInlinePreviewBitmap(encoded))
        assertTrue("${thumb.width}x${thumb.height}", minOf(thumb.width, thumb.height) >= 144)
    }
}
