package com.fileapex.security.tls

import java.security.Provider
import javax.net.ssl.SSLContext

/** Owns which TLS stack builds the LAN mTLS contexts. Android installs its bundled Conscrypt here at launch; the desktop uses the JDK's. */
object TlsContexts {
    @Volatile
    var provider: Provider? = null

    fun newContext(): SSLContext = provider?.let { SSLContext.getInstance("TLS", it) } ?: SSLContext.getInstance("TLS")
}
