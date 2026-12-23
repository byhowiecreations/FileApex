package com.fileapex.security.tls

import com.fileapex.platform.DesktopPlatformPaths

internal actual fun postQuantumTls(): Boolean =
    desktopPostQuantumTls(stackHasPostQuantum, DesktopPlatformPaths.isMacOs(), System.getProperty("os.version").orEmpty())

/** The Mac takes connections with the JDK's TLS but dials peers with Apple's, which offers post-quantum groups from macOS 26 on. */
internal fun desktopPostQuantumTls(jdk: Boolean, mac: Boolean, osVersion: String): Boolean =
    jdk && (!mac || (osVersion.substringBefore('.').toIntOrNull() ?: 0) >= FIRST_POST_QUANTUM_MACOS)

private const val FIRST_POST_QUANTUM_MACOS = 26
