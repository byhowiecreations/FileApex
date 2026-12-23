package com.fileapex.security.tls

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow

/** This device's own TLS pin and listener port, published by the platform once the identity is loaded. */
object LocalTlsInfo {
    @Volatile
    var pin: String = ""

    @Volatile
    var port: Int = 0

    /** [TlsRotationProof] as JSON while this device recently replaced its key; blank otherwise. */
    @Volatile
    var rotation: String = ""

    /** True while the TLS identity cannot be opened and this device serves no TLS, so pinned peers refuse it. */
    val unavailable = MutableStateFlow(false)
}
