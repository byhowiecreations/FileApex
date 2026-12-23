package com.fileapex.notice

import com.fileapex.membership.ed25519Verify

actual fun noticeVerifySignature(message: ByteArray, signature: ByteArray, publicKeys: List<ByteArray>): Boolean =
    publicKeys.any { ed25519Verify(it, message, signature) }

actual fun noticeTrustedKeys(): List<ByteArray> = NoticeTrustedKeys.all()
