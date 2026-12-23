@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security

import com.fileapex.applecrypto.FAKeychain
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.settings.SecretSealer
import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.security.crypto.AesGcm
import com.fileapex.security.crypto.CryptoException
import com.fileapex.security.crypto.secureRandomBytes
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.crypto.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.cinterop.IntVar
import kotlinx.io.IOException

private const val ERR_SEC_ITEM_NOT_FOUND = -25300
private const val ERR_SEC_INTERACTION_NOT_ALLOWED = -25308

/** Thin Kotlin face of the Keychain generic-password items; a locked device is reported as [SecretUnavailableException], never as a missing item. */
object AppleKeychain {
    fun read(service: String, account: String): ByteArray? = memScoped {
        val status = alloc<IntVar>()
        val data = FAKeychain.readWithService(service, account, status.ptr)
        when (val code = status.value) {
            0 -> data?.toByteArray() ?: throw IOException("Keychain returned no data")
            ERR_SEC_ITEM_NOT_FOUND -> null
            ERR_SEC_INTERACTION_NOT_ALLOWED -> throw SecretUnavailableException("Keychain is locked")
            else -> throw IOException("Keychain read failed ($code)")
        }
    }

    fun write(service: String, account: String, bytes: ByteArray) {
        val code = FAKeychain.writeWithService(service, account, bytes.toNSData())
        if (code != 0) throw IOException("Keychain write failed ($code)")
    }

    fun delete(service: String, account: String) {
        val code = FAKeychain.deleteWithService(service, account)
        if (code != 0) throw IOException("Keychain delete failed ($code)")
    }
}

/** Wraps secrets with a random AES-256 key that stays in the Keychain; a blob is a 12 byte nonce, the ciphertext and the tag. */
class KeychainSecretSealer(private val service: String) : SecretSealer {
    private val lock = Lock()
    private var cached: ByteArray? = null

    private fun key(createIfMissing: Boolean): ByteArray {
        cached?.let { return it }
        val stored = AppleKeychain.read(service, ACCOUNT)
        if (stored != null) {
            if (stored.size != AesGcm.KEY_BYTES) throw IOException("Stored wrapping key has the wrong size")
            return stored.also { cached = it }
        }
        if (!createIfMissing) throw CryptoException("The wrapping key is gone")
        return secureRandomBytes(AesGcm.KEY_BYTES).also { AppleKeychain.write(service, ACCOUNT, it); cached = it }
    }

    override fun seal(plain: ByteArray): ByteArray {
        val nonce = secureRandomBytes(AesGcm.NONCE_BYTES)
        return nonce + AesGcm.seal(lock.withLock { key(true) }, nonce, ByteArray(0), plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.size < AesGcm.NONCE_BYTES + AesGcm.TAG_BYTES) throw CryptoException("sealed blob is too short")
        return AesGcm.open(lock.withLock { key(false) }, sealed.copyOfRange(0, AesGcm.NONCE_BYTES), ByteArray(0), sealed, AesGcm.NONCE_BYTES, sealed.size - AesGcm.NONCE_BYTES)
    }

    private companion object {
        const val ACCOUNT = "master"
    }
}
