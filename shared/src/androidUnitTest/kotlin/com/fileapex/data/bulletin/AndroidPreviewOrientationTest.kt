package com.fileapex.data.bulletin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidPreviewOrientationTest {
    @Test
    fun aPhotoTakenUprightIsUprightInThePreview() {
        val picture = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, 400f, 600f, Paint().apply { color = Color.RED })
        }
        val plain = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        // Exif with one entry: orientation 6, a phone held upright.
        val exif = "Exif".toByteArray() + byteArrayOf(0, 0, 0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val file = File.createTempFile("fileapex-photo", ".jpg")
        try {
            file.writeBytes(plain.copyOf(2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (exif.size + 2).toByte()) + exif + plain.copyOfRange(2, plain.size))
            val bytes = Base64.getDecoder().decode(checkNotNull(BulletinMediaHelper.buildImagePreviewBase64(file.path)))
            val preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(240 to 320, preview.width to preview.height)
            val top = preview.getPixel(120, 60)
            assertTrue("the red half is on top", Color.red(top) > 200 && Color.blue(top) < 60)
        } finally {
            file.delete()
        }
    }
}
