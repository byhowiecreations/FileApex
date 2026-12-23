package com.fileapex.platform

/** The connect or read ran out of time. */
expect fun isSocketTimeout(error: Throwable): Boolean

/** The network said the peer cannot be reached: refused, no route, unknown host, port unreachable. */
expect fun isPeerUnreachable(error: Throwable): Boolean

/** The file is missing or the app may not open it. */
expect fun isFileAccessFailure(error: Throwable): Boolean

/** The platform's own guess of a MIME type from a file name, or null. */
expect fun guessContentTypeFromName(name: String): String?
