package com.fileapex.di

import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.device.DeviceRepository
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.membership.ChainState
import com.fileapex.membership.PairSecretAgreement
import com.fileapex.membership.PairSecretBook
import com.fileapex.membership.PairSecretSync
import com.fileapex.membership.PairSecrets
import com.fileapex.network.FileApexClient
import com.fileapex.network.PairSecretLink
import com.fileapex.security.tls.postQuantumTls

/** Builds what agrees on pair secrets, from the roster, the chain and the pinned connections of the running app. */
internal object PairSecretWiring {
    /** Null where this device's TLS has no post-quantum groups: a secret sent over it would protect nothing. */
    fun create(
        selfId: String,
        database: FileApexDatabase,
        book: PairSecretBook,
        repository: DeviceRepository,
        client: FileApexClient,
        chain: suspend () -> ChainState,
        onAgreed: suspend () -> Unit
    ): PairSecrets? {
        if (!postQuantumTls()) return null
        val agreement = PairSecretAgreement(
            selfId, database.pairSecretDao(), book,
            ownKeys = { ClipboardE2ee.keyPair() },
            peerKey = { id -> if (chain().member(id)?.active == true) repository.getDevice(id)?.publicKey.orEmpty() else "" }
        )
        val link = PairSecretLink(client) { device -> FileApexServices.presenceMonitor.endpointIfOnline(device)?.let { it.host to it.port } }
        val sync = PairSecretSync(
            online = { FileApexServices.presenceMonitor.onlineDeviceIds.value },
            devices = { repository.listDevices() },
            chain = chain,
            settled = agreement::settled,
            agree = { device -> link.over(device) { route -> agreement.agree(device.deviceId) { route.secret(it) } } },
            onAgreed = onAgreed,
            purgeExpired = agreement::purgeExpired
        )
        return PairSecrets(agreement, sync)
    }
}
