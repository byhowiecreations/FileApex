package com.fileapex.di

import com.fileapex.security.crypto.EcdsaP256Signer
import com.fileapex.security.crypto.JcaEcdsaP256Signer
import java.security.KeyPairGenerator

internal actual fun newTestEcSigner(): EcdsaP256Signer {
    val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    return JcaEcdsaP256Signer(pair.private, pair.public)
}
