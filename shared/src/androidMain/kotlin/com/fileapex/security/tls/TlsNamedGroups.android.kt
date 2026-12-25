package com.fileapex.security.tls

import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket

internal actual fun setNamedGroups(parameters: SSLParameters, groups: Array<String>) = Unit

internal actual val tlsAfterHello: ((SSLContext, Socket, ByteArray) -> SSLSocket)? = null
