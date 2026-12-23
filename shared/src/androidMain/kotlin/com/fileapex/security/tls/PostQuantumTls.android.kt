package com.fileapex.security.tls

/** The bundled Conscrypt offers post-quantum groups; the F-Droid build has only the phone's own TLS, which may not. */
internal actual fun postQuantumTls(): Boolean = TlsContexts.provider != null
