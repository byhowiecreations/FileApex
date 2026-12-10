package com.fileapex.security.tls

import com.fileapex.data.settings.SecretUnavailableException
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.security.FileKeyVault
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec
import com.fileapex.util.cancellableCatching

/**
 * Random AES key kept in the login Keychain through the `security` tool, which is also the only reader,
 * so no access prompt appears. The key is briefly visible in this user's process list while it is added.
 */
class MacKeychainTlsVault(private val service: String = SERVICE) : TlsSecretVault {
    override val scheme = SCHEME

    override fun seal(plain: ByteArray) = GcmBlob.sealWithRandomIv(key(), plain)
    override fun open(sealed: ByteArray) = GcmBlob.open(key(), sealed)

    @Volatile private var cachedKey: SecretKeySpec? = null

    /**
     * Only an item the keychain reports as missing is created. A locked keychain, a denied prompt or a timeout means the
     * key may exist, and making a new one over it would orphan everything sealed with it.
     */
    @Synchronized
    private fun key(): SecretKeySpec {
        cachedKey?.let { return it }
        val (code, out) = cancellableCatching { run("find-generic-password", "-s", service, "-a", ACCOUNT, "-w") }
            .getOrElse { throw SecretUnavailableException("the keychain could not be asked", it) }
        if (code == 0) {
            val hex = out.trim()
            if (hex.length != 64) throw SecretUnavailableException("the keychain item is not a wrapping key")
            return SecretKeySpec(ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }, "AES")
                .also { cachedKey = it }
        }
        if (code != ITEM_NOT_FOUND) throw SecretUnavailableException("the keychain could not be read ($code)")
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val hex = fresh.joinToString("") { "%02x".format(it) }
        // Passed on stdin to `security -i`, so the key never appears in a process list.
        cancellableCatching { addViaStdin(hex) }.getOrElse { throw SecretUnavailableException("the keychain could not be written", it) }
        val (readBack, stored) = run("find-generic-password", "-s", service, "-a", ACCOUNT, "-w")
        if (readBack != 0 || stored.trim() != hex) throw SecretUnavailableException("the keychain did not keep the new key")
        return SecretKeySpec(fresh, "AES").also { cachedKey = it }
    }

    private fun addViaStdin(hex: String) {
        val process = ProcessBuilder(listOf("/usr/bin/security", "-i")).redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write("add-generic-password -s $service -a $ACCOUNT -w $hex\n") }
        process.inputStream.bufferedReader().readText()
        check(process.waitFor(10, TimeUnit.SECONDS)) { "security timed out" }
    }

    private fun run(vararg args: String): Pair<Int, String> {
        val process = ProcessBuilder(listOf("/usr/bin/security") + args).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        check(process.waitFor(10, TimeUnit.SECONDS)) { "security timed out" }
        return process.exitValue() to out
    }

    companion object {
        private const val SCHEME = 2
        const val SERVICE = "com.fileapex.tls"
        const val ACCOUNT = "wrap-key"
        /** errSecItemNotFound as `security` reports it. */
        private const val ITEM_NOT_FOUND = 44
    }
}

/** Windows DPAPI, bound to the signed-in user. */
class WindowsDpapiTlsVault : TlsSecretVault {
    override val scheme = SCHEME

    @Structure.FieldOrder("cbData", "pbData")
    class DataBlob : Structure() {
        @JvmField var cbData: Int = 0
        @JvmField var pbData: Pointer? = null
    }

    private interface Crypt32 : Library {
        fun CryptProtectData(
            dataIn: DataBlob, description: WString?, entropy: DataBlob?, reserved: Pointer?,
            prompt: Pointer?, flags: Int, dataOut: DataBlob
        ): Boolean

        fun CryptUnprotectData(
            dataIn: DataBlob, description: Pointer?, entropy: DataBlob?, reserved: Pointer?,
            prompt: Pointer?, flags: Int, dataOut: DataBlob
        ): Boolean
    }

    private interface Kernel32 : Library {
        fun LocalFree(handle: Pointer?): Pointer?
    }

    override fun seal(plain: ByteArray) = transform(plain, protect = true)
    override fun open(sealed: ByteArray) = transform(sealed, protect = false)

    private fun transform(input: ByteArray, protect: Boolean): ByteArray {
        val crypt = Native.load("Crypt32", Crypt32::class.java)
        val kernel = Native.load("Kernel32", Kernel32::class.java)
        val memory = Memory(input.size.toLong()).also { it.write(0, input, 0, input.size) }
        val inBlob = DataBlob().also { it.cbData = input.size; it.pbData = memory }
        val outBlob = DataBlob()
        val ok = if (protect) {
            crypt.CryptProtectData(inBlob, null, null, null, null, UI_FORBIDDEN, outBlob)
        } else {
            crypt.CryptUnprotectData(inBlob, null, null, null, null, UI_FORBIDDEN, outBlob)
        }
        check(ok) { "dpapi call failed" }
        try {
            return checkNotNull(outBlob.pbData).getByteArray(0, outBlob.cbData)
        } finally {
            kernel.LocalFree(outBlob.pbData)
        }
    }

    private companion object {
        const val SCHEME = 3
        const val UI_FORBIDDEN = 0x1
    }
}

object DesktopTlsIdentity {
    /** One store per process: the server front, the JVM client and the native Mac client must share one identity. */
    fun store(): TlsIdentityStore = shared

    private val shared: TlsIdentityStore by lazy { create() }

    private fun create(): TlsIdentityStore {
        val directory = File(DesktopPlatformPaths.applicationSupportDirectory(), "tls")
        val vaults = when (DesktopPlatformPaths.desktopOs) {
            DesktopPlatformPaths.DesktopOs.MacOs -> listOf(MacKeychainTlsVault())
            DesktopPlatformPaths.DesktopOs.Windows -> listOf(WindowsDpapiTlsVault())
            DesktopPlatformPaths.DesktopOs.Linux,
            DesktopPlatformPaths.DesktopOs.Other -> listOf(
                LinuxTlsVault(
                    FileKeyVault(File(directory, "keys"), "tls-wrap.key"),
                    sealedFiles = listOf(File(directory, "tls_identity.v1"), File(directory, "signing_key.v1"))
                )
            )
        }
        return TlsIdentityStore(directory, vaults)
    }
}
