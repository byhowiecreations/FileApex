package com.fileapex.security.tls

import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket

/** JDK 27 lists X25519MLKEM768 as supported but keeps SecP384r1MLKEM1024 off its supported list until it is set explicitly, so the stronger group cannot be tested for directly. */
internal val stackHasPostQuantum: Boolean by lazy { SSLContext.getDefault().supportedSSLParameters.namedGroups?.contains("X25519MLKEM768") == true }

internal actual val tlsAfterHello: ((SSLContext, Socket, ByteArray) -> SSLSocket)? =
    if (stackHasPostQuantum) { context, raw, hello -> context.socketFactory.createSocket(raw, hello.inputStream(), true) as SSLSocket } else null

internal actual fun setNamedGroups(parameters: SSLParameters, groups: Array<String>) {
    if (stackHasPostQuantum) parameters.namedGroups = groups
}
