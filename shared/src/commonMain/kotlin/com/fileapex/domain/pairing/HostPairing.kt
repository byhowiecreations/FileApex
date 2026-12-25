package com.fileapex.domain.pairing

import com.fileapex.di.FileApexServices
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.security.tls.ClassicalKeyExchange
import com.fileapex.security.tls.LocalTlsInfo
import com.fileapex.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** What this device offers to a device that wants to pair with it, shared by the Add Device screen and the command line. */
object HostPairing {
    /** Null when there is no usable LAN address. The payload carries the TLS key and port, which exist only once the share server is up. */
    suspend fun buildPayload(): PairingPayload? = withContext(Dispatchers.IO) {
        ServerLifecycleManager.ensureRunning()
        val host = NetworkUtils.preferredLanIpv4()
        if (!NetworkUtils.isUsableLanIpv4(host)) return@withContext null
        val live = FileApexServices.localIdentity
        PairingPayloadFactory.create(
            deviceId = live.deviceId,
            deviceName = live.deviceName,
            host = host,
            port = live.sharePort,
            rootPath = live.rootPath,
            pinRequired = FileApexServices.settings.pin.requiredEnabled.value,
            tlsPin = LocalTlsInfo.pin,
            tlsPort = LocalTlsInfo.port,
            pairingSecret = SecurePairingProof.newSecretHex(),
            classicalKeyExchange = ClassicalKeyExchange.advertised().isNotEmpty()
        )
    }
}
