package com.fileapex.platform

/** The received files the iPhone's Photos app can hold. */
object PhotoLibraryMedia {
    enum class Kind { Picture, Video }

    private val pictures = setOf("jpg", "jpeg", "png", "heic", "heif", "gif", "tif", "tiff")
    private val videos = setOf("mov", "mp4", "m4v")

    fun kindOf(fileName: String): Kind? {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0) return null
        val ext = fileName.substring(dot + 1).lowercase()
        return when (ext) {
            in pictures -> Kind.Picture
            in videos -> Kind.Video
            else -> null
        }
    }

    fun isMedia(fileName: String): Boolean = kindOf(fileName) != null
}
