package com.fileapex.platform

import java.io.File
import javax.imageio.ImageIO

actual fun readLocalFileDetails(absolutePath: String): LocalFileDetails? {
    val file = File(absolutePath)
    if (!file.exists()) return null
    val (width, height) = if (file.isFile) imageSize(file) else null to null
    // Desktop has no cheap media length reader without a codec library, so duration stays unknown.
    return LocalFileDetails(localCreatedEpochMs(file), width, height, durationMs = null)
}

/** Reads only the image header through the matching ImageIO reader; never decodes pixels. */
private fun imageSize(file: File): Pair<Int?, Int?> {
    val input = ImageIO.createImageInputStream(file) ?: return null to null
    input.use { stream ->
        val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: return null to null
        try {
            reader.setInput(stream, true, true)
            return reader.getWidth(0) to reader.getHeight(0)
        } catch (error: java.io.IOException) {
            return null to null
        } finally {
            reader.dispose()
        }
    }
}
