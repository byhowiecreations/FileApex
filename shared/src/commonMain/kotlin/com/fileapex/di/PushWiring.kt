package com.fileapex.di

import com.fileapex.data.db.isDockerNode
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.network.PairSecretLink
import com.fileapex.push.FileWaitingPush
import com.fileapex.push.PushAddress
import com.fileapex.push.PushAddressSharing
import com.fileapex.push.PushRelayClient
import com.fileapex.push.ThisIphone
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Builds what gives out this iPhone's push address and what uses the address of another iPhone. */
internal object PushWiring {
    private val settings get() = FileApexServices.settings.push

    val sharing: PushAddressSharing by lazy {
        val presence = FileApexServices.presenceMonitor
        val repository = FileApexServices.deviceRepository
        val link = PairSecretLink(FileApexServices.client) { device -> presence.endpointIfOnline(device)?.let { it.host to it.port } }
        PushAddressSharing(
            settings,
            address = { ThisIphone.address.value },
            online = { presence.onlineDeviceIds.value },
            members = { repository.listDevices().filterNot { it.isRemoved || it.isDockerNode() }.map { it.deviceId }.toSet() },
            send = { id, address -> repository.getDevice(id)?.let { device -> link.over(device) { it.pushAddress(address) } } }
        )
    }

    val waiting: FileWaitingPush by lazy {
        val relay = PushRelayClient({ FileApexServices.httpClient }, { loadLocalIdentity().deviceName })
        FileWaitingPush(
            address = settings::peer,
            send = relay::fileWaiting,
            // The iPhone may have given a newer address while Apple was answering.
            forget = { id, dead -> if (settings.peer(id) == dead) settings.forgetPeer(id) }
        )
    }

    fun store(deviceId: String, address: PushAddress) = settings.putPeer(deviceId, address)

    suspend fun runSharing() = coroutineScope {
        launch { sharing.run() }
        combine(ThisIphone.address, FileApexServices.presenceMonitor.onlineDeviceIds) { _, _ -> }
            .collect { sharing.poke() }
    }
}
