package com.fileapex.cloud

/**
 * One write to a device's Firestore document. Both backends send exactly this, so what Google holds is decided here.
 * [removed] is deleted by name: a merge keeps a field that is only left out, with the value an older version stored.
 */
internal class CloudDeviceWrite(val fields: Map<String, Any>) {
    val removed: Set<String> get() = PLAIN_FIELDS

    private companion object {
        /** Name and address travel only in the sealed fields; paired devices get the start folder from each other. */
        val PLAIN_FIELDS = setOf("rootPath", "deviceName", "lastKnownIp")
    }
}

/** The real port is sealed. Versions up to 0.24.2 read a missing port as 8080, so the field stays until none is supported. */
private const val PORT_IS_SEALED = 0

internal fun CloudDeviceRecord.firestoreWrite() = CloudDeviceWrite(
    mapOf(
        "deviceId" to deviceId,
        "port" to PORT_IS_SEALED,
        "publicKeyHash" to publicKeyHash,
        "platform" to platform,
        "clientVersion" to clientVersion,
        "clientVersionCode" to clientVersionCode,
        "updatedAtEpochMs" to updatedAtEpochMs,
        "hardwareFingerprint" to hardwareFingerprint,
        "membershipVersion" to membershipVersion,
        "membershipProtocol" to membershipProtocol
    ) + sealed
)

internal fun CloudDevicePresence.firestoreWrite() = CloudDeviceWrite(
    mapOf(
        "deviceId" to deviceId,
        "port" to PORT_IS_SEALED,
        "publicKeyHash" to publicKeyHash,
        "platform" to platform,
        "clientVersion" to clientVersion,
        "clientVersionCode" to clientVersionCode,
        "updatedAtEpochMs" to updatedAtEpochMs,
        "hardwareFingerprint" to hardwareFingerprint,
        "membershipVersion" to membershipVersion,
        "membershipProtocol" to membershipProtocol
    ) + sealed
)

internal fun renameWrite(updatedAtEpochMs: Long, sealed: Map<String, String>) =
    CloudDeviceWrite(mapOf("updatedAtEpochMs" to updatedAtEpochMs) + sealed)
