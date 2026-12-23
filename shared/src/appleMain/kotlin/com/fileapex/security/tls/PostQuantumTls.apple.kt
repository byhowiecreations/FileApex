package com.fileapex.security.tls

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSProcessInfo

/** Apple's TLS offers post-quantum groups from version 26 of its systems on. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun postQuantumTls(): Boolean =
    NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion } >= FIRST_POST_QUANTUM_VERSION

private const val FIRST_POST_QUANTUM_VERSION = 26L
