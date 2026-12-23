package com.fileapex.platform

import kotlinx.io.files.FileNotFoundException
import kotlinx.io.IOException
import platform.UniformTypeIdentifiers.UTType

/** Raised by the Apple socket layer when a connect or read ran out of time. */
class SocketTimeoutIOException(message: String) : IOException(message)

/** Raised by the Apple socket layer when the peer cannot be reached. */
class PeerUnreachableIOException(message: String) : IOException(message)

/** Raised when the system refuses access to a path. */
class FileAccessDeniedIOException(message: String) : IOException(message)

actual fun isSocketTimeout(error: Throwable): Boolean = error is SocketTimeoutIOException

actual fun isPeerUnreachable(error: Throwable): Boolean = error is PeerUnreachableIOException

actual fun isFileAccessFailure(error: Throwable): Boolean = error is FileNotFoundException || error is FileAccessDeniedIOException

actual fun guessContentTypeFromName(name: String): String? {
    val extension = name.substringAfterLast('.', "")
    if (extension.isEmpty()) return null
    return UTType.typeWithFilenameExtension(extension)?.preferredMIMEType
}
