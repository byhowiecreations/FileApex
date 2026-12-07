package com.fileapex.platform

/** F-Droid accepts no prebuilt native libraries, so this build keeps the OS TLS stack and its classical key exchange. */
object AndroidTlsProvider {
    fun install() = Unit
}
