package com.fileapex.security.tls

/** The bundled Conscrypt offers post-quantum groups; the phone's own TLS may not. */
internal actual fun postQuantumTls(): Boolean = TlsContexts.provider != null
