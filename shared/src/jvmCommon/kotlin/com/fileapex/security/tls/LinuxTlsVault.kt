package com.fileapex.security.tls

import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.security.CommandRunner
import com.fileapex.security.FileKeyVault
import com.fileapex.security.ProcessCommandRunner
import com.fileapex.security.SecretAes
import com.fileapex.util.cancellableCatching
import java.io.File
import java.security.SecureRandom

/**
 * Linux: the TLS identity and signing key are wrapped by a key in the desktop keyring (`secret-tool`, libsecret) when
 * there is one, otherwise by [fileKey], an owner-only key file. Never clear text. Each sealed blob records which key
 * wrapped it. A keyring key is created only while none of [sealedFiles] already depends on one, so a keyring that is
 * briefly unreadable can never replace a key the stored identity needs; a blob whose keyring key is gone is reported,
 * not replaced.
 */
class LinuxTlsVault(
    private val fileKey: FileKeyVault,
    private val runner: CommandRunner = ProcessCommandRunner,
    private val sealedFiles: List<File> = emptyList()
) : TlsSecretVault {
    override val scheme = SCHEME
    @Volatile private var keyringKey: ByteArray? = null

    override fun seal(plain: ByteArray): ByteArray {
        keyringKeyOrNull(create = noFileUsesTheKeyring())?.let { return byteArrayOf(KIND_KEYRING) + SecretAes.seal(it, plain) }
        return byteArrayOf(KIND_FILE) + fileKey.seal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.isNotEmpty()) { "sealed blob empty" }
        val body = sealed.copyOfRange(1, sealed.size)
        return when (sealed[0]) {
            KIND_KEYRING -> SecretAes.open(
                keyringKeyOrNull(create = false) ?: throw SecretUnavailableException("the desktop keyring key cannot be read"),
                body
            )
            KIND_FILE -> fileKey.open(body)
            else -> error("unknown sealed kind")
        }
    }

    private fun noFileUsesTheKeyring(): Boolean = sealedFiles.none { file ->
        val head = cancellableCatching("LinuxTlsVault: reading a sealed file header") {
            if (file.isFile) file.inputStream().use { it.readNBytes(2) } else ByteArray(0)
        }.getOrDefault(ByteArray(0))
        head.size == 2 && head[0].toInt() == SCHEME && head[1] == KIND_KEYRING
    }

    @Synchronized
    private fun keyringKeyOrNull(create: Boolean): ByteArray? {
        keyringKey?.let { return it }
        val found = cancellableCatching("LinuxTlsVault: reading the keyring key") { lookup() }.getOrNull()
        if (found != null) return found.also { keyringKey = it }
        if (!create) return null
        val fresh = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        val stored = cancellableCatching("LinuxTlsVault: storing the keyring key") {
            runner.run(listOf("secret-tool", "store", "--label=FileApex security key", "service", SERVICE, "account", ACCOUNT), fresh.toHex()).first == 0
        }.getOrDefault(false)
        if (!stored || !fresh.contentEquals(cancellableCatching("LinuxTlsVault: checking the keyring key") { lookup() }.getOrNull())) return null
        return fresh.also { keyringKey = it }
    }

    private fun lookup(): ByteArray? {
        val (code, out) = runner.run(listOf("secret-tool", "lookup", "service", SERVICE, "account", ACCOUNT), null)
        val hex = out.trim()
        if (code != 0 || hex.length != KEY_BYTES * 2) return null
        return ByteArray(KEY_BYTES) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        const val SCHEME = 6
        const val KIND_KEYRING: Byte = 1
        const val KIND_FILE: Byte = 2
        private const val SERVICE = "com.fileapex.tls"
        private const val ACCOUNT = "wrap-key"
        private const val KEY_BYTES = 32
    }
}
