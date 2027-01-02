package com.fileapex.data.bulletin

private val NOTES_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")

fun notesAttachmentIsImage(name: String?): Boolean {
    if (name.isNullOrBlank()) return false
    // iPhone originals are upper case: IMG_1234.HEIC.
    return name.substringAfterLast('.', "").lowercase() in NOTES_IMAGE_EXTENSIONS
}
