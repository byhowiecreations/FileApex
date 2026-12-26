package com.fileapex.data.files

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Real JPEG and PNG pictures with details added in every place a camera or an editor puts them. */
internal object TestPhotos {
    private const val DETAIL = "SECRETPLACE"

    private fun picture() = BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB).also { image ->
        for (x in 0 until 160) for (y in 0 until 120) image.setRGB(x, y, (x * 7919 + y * 104729) and 0xFFFFFF)
    }

    fun hasDetails(bytes: ByteArray) = DETAIL in String(bytes, Charsets.ISO_8859_1)

    fun pixels(bytes: ByteArray): List<Int> = checkNotNull(ImageIO.read(bytes.inputStream())).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width).toList() }

    fun plainJpeg(progressive: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val param = writer.defaultWriteParam
        if (progressive) param.progressiveMode = ImageWriteParam.MODE_DEFAULT
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            writer.write(null, IIOImage(picture(), null, null), param)
        }
        writer.dispose()
        return out.toByteArray()
    }

    private fun segment(marker: Int, body: ByteArray) =
        byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body

    fun exif(orientation: Int): ByteArray = "Exif\u0000\u0000".toByteArray() + ByteBuffer.allocate(26)
        .put("MM".toByteArray()).putShort(42).putInt(8).putShort(1)
        .putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0).putInt(0).array() + DETAIL.toByteArray()

    val iccProfile: ByteArray = segment(0xE2, "ICC_PROFILE\u0000".toByteArray() + byteArrayOf(1, 1) + "COLOURS".toByteArray())

    fun jpegWithDetails(progressive: Boolean = false, orientation: Int = 6): ByteArray {
        val plain = plainJpeg(progressive)
        val details = segment(0xE1, exif(orientation)) +
            segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000$DETAIL".toByteArray()) +
            iccProfile +
            segment(0xE2, "MPF\u0000$DETAIL".toByteArray()) +
            segment(0xED, "Photoshop 3.0\u0000$DETAIL".toByteArray()) +
            segment(0xFE, DETAIL.toByteArray())
        // A second picture and a film clip behind the end, as phones add for gain maps and motion photos.
        return plain.copyOf(2) + details + plain.copyOfRange(2, plain.size) + plain.copyOf(2) + segment(0xE1, exif(1)) + "ftypmp42$DETAIL".toByteArray()
    }

    fun plainPng(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(picture(), "png", it) }.toByteArray()

    private fun chunk(type: String, body: ByteArray): ByteArray {
        val crc = CRC32().apply { update(type.toByteArray()); update(body) }.value.toInt()
        return ByteBuffer.allocate(12 + body.size).putInt(body.size).put(type.toByteArray()).put(body).putInt(crc).array()
    }

    fun pngWithDetails(): ByteArray {
        val plain = plainPng()
        val afterHeader = 8 + 25
        val details = chunk("gAMA", byteArrayOf(0, 0, 0xB1.toByte(), 0x8F.toByte())) + chunk("eXIf", exif(1)) +
            chunk("tEXt", "Comment\u0000$DETAIL".toByteArray()) + chunk("iTXt", "XML:com.adobe.xmp\u0000$DETAIL".toByteArray())
        return plain.copyOf(afterHeader) + details + plain.copyOfRange(afterHeader, plain.size) + DETAIL.toByteArray()
    }

    fun heic(): ByteArray = ByteBuffer.allocate(64).putInt(24).put("ftypheic".toByteArray()).putInt(0).put("mif1heic".toByteArray()).array()
}
