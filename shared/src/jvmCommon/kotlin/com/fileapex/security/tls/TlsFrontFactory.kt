package com.fileapex.security.tls

import com.fileapex.di.FileApexServices
import com.fileapex.data.device.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import com.fileapex.util.cancellableCatching

/** Builds the TLS front for the platform's identity store. */
object TlsFrontFactory {
    private const val PREFERRED_OFFSET = 1

    /** Registers the factory. [storeProvider] may return null before the platform context exists. */
    fun install(storeProvider: () -> TlsIdentityStore?) {
        PeerTlsConnector.configure(storeProvider)
        com.fileapex.membership.ChainSigning.provider = {
            cancellableCatching("reading the signing key for the TLS front") { storeProvider()?.signingKeys?.signer(FileApexServices.localIdentity.deviceId) }.getOrNull()
        }
        com.fileapex.membership.ChainSigning.renew = { storeProvider()?.signingKeys?.replaceForRejoin() }
        com.fileapex.membership.ChainSigning.keys = { storeProvider()?.signingKeys }
        TlsIdentityRenewal.renew = {
            val store = storeProvider() ?: error("no TLS identity store")
            store.replaceForRejoin()
            store.signingKeys.replaceForRejoin()
            com.fileapex.network.ServerLifecycleManager.stop()
            com.fileapex.network.ServerLifecycleManager.ensureRunning()
            TlsIdentityRenewal.afterRenewal.forEach { it() }
        }
        TlsIdentityRenewal.rotate = {
            val store = storeProvider() ?: error("no TLS identity store")
            store.regenerate()
            com.fileapex.network.ServerLifecycleManager.stop()
            com.fileapex.network.ServerLifecycleManager.ensureRunning()
            TlsIdentityRenewal.afterRenewal.forEach { it() }
        }
        TlsFrontProvider.factory = { bindHost -> create(storeProvider(), bindHost) }
    }

    internal fun openIdentity(store: TlsIdentityStore?): TlsIdentity? {
        // No store yet means the platform context is still starting, not that the identity is broken.
        if (store == null) return null
        return try {
            store.getOrCreate().also { LocalTlsInfo.unavailable.value = false }
        } catch (e: TlsIdentityUnavailableException) {
            println("TlsFront: identity unavailable, TLS off - ${e.message}")
            LocalTlsInfo.unavailable.value = true
            null
        }
    }

    private fun create(store: TlsIdentityStore?, bindHost: String): TlsFront? {
        store ?: return null
        val identity = openIdentity(store) ?: return null
        LocalTlsInfo.pin = identity.pin
        LocalTlsInfo.rotation = store.currentRotationProof(identity)?.let(TlsRotation::encode).orEmpty()
        val repository = FileApexServices.deviceRepository
        val directory = RosterTlsPeerDirectory()
        directory.refresh(runBlocking { repository.pinEntries() })
        val httpPort = FileApexServices.localIdentity.sharePort
        val server = TlsFrontServer(
            identity = { identity },
            directory = directory,
            bindHost = bindHost,
            preferredPort = httpPort + PREFERRED_OFFSET,
            bridgePort = freeLoopbackPort(),
            allowUnpinned = { com.fileapex.domain.pairing.LanPairingDiscovery.isHostingPairing() },
            log = { message, error ->
                if (error != null) println("TlsFront: $message :: ${error.message}") else println("TlsFront: $message")
            }
        )
        return RosterWatchingFront(server, repository, directory)
    }

    private fun freeLoopbackPort(): Int =
        ServerSocket(0, 1, TlsFrontServer.BRIDGE_ADDRESS).use { it.localPort }
}

/** Keeps the pin directory in step with the roster for as long as the front runs. */
private class RosterWatchingFront(
    private val inner: TlsFrontServer,
    private val repository: DeviceRepository,
    private val directory: RosterTlsPeerDirectory
) : TlsFront {
    private var scope: CoroutineScope? = null

    override val bridgePort: Int get() = inner.bridgePort

    override fun start(): Int {
        val port = inner.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also {
            repository.observePinEntries().onEach { entries ->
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
