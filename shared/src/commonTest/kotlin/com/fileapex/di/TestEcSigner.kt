package com.fileapex.di

import com.fileapex.security.crypto.EcdsaP256Signer

/** A fresh P-256 signer from the platform's own crypto, so the chain tests run on the keys each platform really uses. */
internal expect fun newTestEcSigner(): EcdsaP256Signer
