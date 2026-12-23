package com.fileapex.domain.companion

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface FlickOutcome {
    data class Sent(val deviceName: String) : FlickOutcome
    data class Failed(val message: String) : FlickOutcome
}

/** Sends a flicked local file to the companion through the same queue-aware path a drop onto a device uses. */
object FlickSender {
    /** The paired device a flick goes to, or null when no companion is set and Simple Home shows none. */
    suspend fun resolveTarget(): PairedDeviceEntity? {
        val settings = FileApexServices.settings
        val selfId = FileApexServices.localIdentity.deviceId
        val peers = FileApexServices.deviceRepository.observeDevices().first()
            .filter { !it.isRemoved && it.deviceId != selfId && it.deviceId != LocalIdentity.LOCAL_DEVICE_ID }
        val id = CompanionDevice.resolve(settings.companion.deviceId.value, settings.pairLink.activeDeviceId.value, peers.map { it.deviceId })
        return peers.firstOrNull { it.deviceId == id }
    }

    suspend fun send(target: PairedDeviceEntity, absolutePath: String): FlickOutcome = withContext(Dispatchers.IO) {
        cancellableCatching("FlickSender send") {
            FileApexServices.transferQueue.sendLocalPathsOrQueue(listOf(absolutePath), listOf(target.deviceId))
        }.fold(
            onSuccess = { outcome ->
                if (outcome.batch?.allFailed != false && !outcome.hadQueue) FlickOutcome.Failed(outcome.message)
                else FlickOutcome.Sent(target.deviceName)
            },
            onFailure = { FlickOutcome.Failed(UserFacingErrors.message(it, "send_failed")) }
        )
    }
}
