package com.fileapex.platform

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.URLConnection
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException

actual typealias WeakRef<T> = java.lang.ref.WeakReference<T>

actual fun isSocketTimeout(error: Throwable): Boolean = error is SocketTimeoutException

actual fun isPeerUnreachable(error: Throwable): Boolean =
    error is ConnectException || error is NoRouteToHostException || error is PortUnreachableException || error is UnknownHostException

actual fun isFileAccessFailure(error: Throwable): Boolean = error is NoSuchFileException || error is AccessDeniedException

actual fun guessContentTypeFromName(name: String): String? = URLConnection.guessContentTypeFromName(name)
