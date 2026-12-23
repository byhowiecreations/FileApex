package com.fileapex.security.tls

/** True when the TLS connections this device makes and takes use a post-quantum key exchange with a peer that offers one. */
internal expect fun postQuantumTls(): Boolean
