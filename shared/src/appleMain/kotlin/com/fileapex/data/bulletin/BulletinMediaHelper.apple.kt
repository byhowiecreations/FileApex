package com.fileapex.data.bulletin

actual object BulletinMediaHelper {
    actual fun buildImagePreviewBase64(absolutePath: String): String? = null

    actual fun isImageFile(fileName: String): Boolean = false
}
