@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.security.tls

import com.fileapex.di.FileApexServices
import com.fileapex.domain.pairing.LanPairingDiscovery
import com.fileapex.membership.ChainSigning
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.security.crypto.toByteArray
import com.fileapex.util.cancellableCatching
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking

private const val PREFERRED_OFFSET = 1

/** Registers the iOS TLS front with the server lifecycle, the way the JVM TlsFrontFactory does for its identity store. */
internal object IosTlsRegistration {
    fun install(
        tls: AppleTlsIdentityStore = AppleTlsIdentityStore,
        signingKeys: AppleSigningKeyStore = AppleSigningKeyStore
    ) {
        ChainSigning.provider = {
            cancellableCatching("reading the signing key for the TLS front") { signingKeys.signer(FileApexServices.localIdentity.deviceId) }.getOrNull()
        }
        ChainSigning.renew = { signingKeys.replaceForRejoin() }
        ChainSigning.keys = { signingKeys }
        TlsIdentityRenewal.renew = {
            tls.replaceForRejoin()
            signingKeys.replaceForRejoin()
            restartServer()
        }
        TlsIdentityRenewal.rotate = {
            tls.regenerate()
            restartServer()
        }
        TlsFrontProvider.factory = { _, bridgePort -> create(tls, bridgePort) }
    }

    private fun restartServer() {
        ServerLifecycleManager.stop()
        ServerLifecycleManager.ensureRunning()
        TlsIdentityRenewal.notifyRenewed()
    }

    private fun create(tls: AppleTlsIdentityStore, bridgePort: Int): TlsFront? {
        val identity = cancellableCatching("IosTlsRegistration opening the TLS identity") { tls.getOrCreate() }.getOrElse {
            println("TlsFront: identity unavailable, TLS off - ${it::class.simpleName}")
            LocalTlsInfo.unavailable.value = true
            return null
        }
        LocalTlsInfo.unavailable.value = false
        LocalTlsInfo.pin = TlsPinFormat.ofSpki(identity.spki.toByteArray())
        LocalTlsInfo.rotation = tls.currentRotationProof()?.let(TlsRotation::encode).orEmpty()
        val repository = FileApexServices.deviceRepository
        val directory = RosterTlsPeerDirectory()
        directory.refresh(runBlocking { repository.pinEntries() })
        val front = IosTlsFront(
            identity = identity,
            directory = directory,
            preferredPort = FileApexServices.localIdentity.sharePort + PREFERRED_OFFSET,
            bridgePort = bridgePort,
            allowUnpinned = { LanPairingDiscovery.isHostingPairing() },
            log = { message, error -> if (error != null) println("TlsFront: $message :: ${error::class.simpleName}") else println("TlsFront: $message") }
        )
        return RosterWatchingIosFront(front, directory)
    }
}

/** Keeps the pin directory in step with the roster for as long as the front runs. */
private class RosterWatchingIosFront(private val inner: IosTlsFront, private val directory: RosterTlsPeerDirectory) : TlsFront {
    private var scope: CoroutineScope? = null

    override val bridgePort: Int get() = inner.bridgePort

    override fun start(): Int {
        val port = inner.start()
        LocalTlsInfo.port = port
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also {
            FileApexServices.deviceRepository.observePinEntries().onEach { entries ->
                directory.refresh(entries)
                inner.revalidate()
            }.launchIn(it)
        }
        return port
    }

    override fun stop() {
        scope?.cancel()
        scope = null
        inner.stop()
    }
}
