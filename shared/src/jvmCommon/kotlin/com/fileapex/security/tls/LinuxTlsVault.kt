package com.fileapex.security.tls

import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.security.CommandRunner
import com.fileapex.security.FileKeyVault
import com.fileapex.security.ProcessCommandRunner
import com.fileapex.security.SecretAes
import com.fileapex.util.cancellableCatching

/**
 * Linux: the TLS identity and signing key are wrapped by [fileKey], an owner-only key file, so a service started before
 * login can open them. Never clear text. An older version wrapped them with a key in the desktop keyring (`secret-tool`,
 * libsecret); such a blob is still opened through the keyring and [needsReseal] makes the store write it again with the
 * key file. A keyring key is never created here, and a blob whose keyring key is gone is reported, not replaced.
 */
class LinuxTlsVault(
    private val fileKey: FileKeyVault,
    private val runner: CommandRunner = ProcessCommandRunner
) : TlsSecretVault {
    override val scheme = SCHEME
    @Volatile private var keyringKey: ByteArray? = null

    override fun seal(plain: ByteArray): ByteArray = byteArrayOf(KIND_FILE) + fileKey.seal(plain)

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.isNotEmpty()) { "sealed blob empty" }
        val body = sealed.copyOfRange(1, sealed.size)
        return when (sealed[0]) {
            KIND_KEYRING -> SecretAes.open(
                keyringKeyOrNull() ?: throw SecretUnavailableException("the desktop keyring key cannot be read"),
                body
            )
            KIND_FILE -> fileKey.open(body)
            else -> error("unknown sealed kind")
        }
    }

    override fun needsReseal(sealed: ByteArray): Boolean = sealed.firstOrNull() == KIND_KEYRING

    @Synchronized
    private fun keyringKeyOrNull(): ByteArray? {
        keyringKey?.let { return it }
        return cancellableCatching("LinuxTlsVault: reading the keyring key") { lookup() }.getOrNull()?.also { keyringKey = it }
    }

    private fun lookup(): ByteArray? {
        val (code, out) = runner.run(listOf("secret-tool", "lookup", "service", SERVICE, "account", ACCOUNT), null)
        val hex = out.trim()
        if (code != 0 || hex.length != KEY_BYTES * 2) return null
        return ByteArray(KEY_BYTES) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    companion object {
        const val SCHEME = 6
        const val KIND_KEYRING: Byte = 1
        const val KIND_FILE: Byte = 2
        private const val SERVICE = "com.fileapex.tls"
        private const val ACCOUNT = "wrap-key"
        private const val KEY_BYTES = 32
    }
}
