package com.fileapex.domain.clipboard

import kotlinx.serialization.Serializable

@Serializable
data class ClipboardSendRequest(
    val senderDeviceId: String,
    val senderDeviceName: String,
    val senderPublicKey: String = "",
    val ciphertext: String = "",
    val capturedAtEpochMs: Long = 0L,
    /** True for something the person sent, false for something they only copied, null from versions before 0.24.6. */
    val sharedOnPurpose: Boolean? = null,
    /** Always empty on the wire. Kept so older clients can decode the payload. */
    val text: String = ""
)

@Serializable
data class ClipboardSendResponse(
    val status: String,
    val recipientDeviceName: String,
    val message: String? = null
)

@Serializable
data class ClipboardStatusResponse(
    /** Whether the device takes a clipboard sent to it. The name dates from when one switch covered both directions. */
    val sharingEnabled: Boolean,
    val deviceId: String = "",
    val deviceName: String = ""
)

@Serializable
data class ClipboardOptInRequest(
    val senderDeviceId: String,
    val senderDeviceName: String,
    val pendingPayload: ClipboardSendRequest? = null
)
