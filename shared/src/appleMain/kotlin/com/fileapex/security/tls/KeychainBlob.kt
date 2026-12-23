package com.fileapex.security.tls

import com.fileapex.security.AppleKeychain

/** Where a small secret blob lives: the Keychain in the app, memory in tests. */
internal interface KeychainBlob {
    fun read(): ByteArray?
    fun write(bytes: ByteArray)
    fun delete()
}

internal class KeychainItemBlob(private val service: String, private val account: String) : KeychainBlob {
    override fun read(): ByteArray? = AppleKeychain.read(service, account)
    override fun write(bytes: ByteArray) = AppleKeychain.write(service, account, bytes)
    override fun delete() = AppleKeychain.delete(service, account)
}
