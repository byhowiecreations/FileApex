package com.fileapex.domain.clipboard

import com.fileapex.cloud.FcmWakeCoordinator
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.i18n.AppI18n
import com.fileapex.util.cancellableCatching

/**
 * What the sender is told when a device takes no clipboard. Versions before 0.24.6 ask their user to turn it on, so they are
 * asked first; a newer device answers that receiving is off, which is its user's choice.
 */
internal object PeerReceivesNoClipboard {
    suspend fun explain(device: PairedDeviceEntity, host: String, port: Int, waiting: ClipboardSendRequest): Throwable {
        val peerName = device.deviceName.ifBlank { AppI18n.t("paired_device") }
        val asksItsUser = cancellableCatching("PeerReceivesNoClipboard: request") {
            FileApexServices.client.clipboard.requestClipboardOptIn(
                host = host,
                port = port,
                senderDeviceId = waiting.senderDeviceId,
                senderDeviceName = waiting.senderDeviceName,
                pendingPayload = waiting
            )
        }.getOrDefault(true)
        if (!asksItsUser) return IllegalStateException(AppI18n.t("peer_clipboard_receive_off", peerName))
        if (PeerPlatform.isAndroid(device.os, device.platform) && FileApexServices.settings.googleAccount.linked.value) {
            cancellableCatching("PeerReceivesNoClipboard: cloud request") {
                FcmWakeCoordinator.dispatchClipboardOptIn(
                    targetDeviceId = device.deviceId,
                    senderDeviceName = waiting.senderDeviceName,
                    pendingPayload = waiting
                )
            }
        }
        return IllegalStateException(AppI18n.t("peer_clipboard_disabled_opt_in_sent", peerName))
    }
}
