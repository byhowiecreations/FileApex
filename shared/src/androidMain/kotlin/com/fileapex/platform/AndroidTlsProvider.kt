package com.fileapex.platform

import com.fileapex.security.tls.TlsContexts
import org.conscrypt.Conscrypt

/** Bundled Conscrypt carries X25519MLKEM768; the OS copy, or one Play services swaps in, may not. Never inserted into the global provider list. */
object AndroidTlsProvider {
    fun install() {
        TlsContexts.provider = Conscrypt.newProvider()
    }
}
