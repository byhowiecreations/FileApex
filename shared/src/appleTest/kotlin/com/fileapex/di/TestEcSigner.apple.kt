package com.fileapex.di

import com.fileapex.security.crypto.AppleP256Key
import com.fileapex.security.crypto.EcdsaP256Signer

internal actual fun newTestEcSigner(): EcdsaP256Signer = AppleP256Key.signer(AppleP256Key.generate())
