package com.fileapex.cloud.seal

import com.fileapex.cloud.CloudDevicePresence
import com.fileapex.cloud.CloudDeviceRecord
import com.fileapex.data.db.seal.FieldSealer

/**
 * Seals the name, address and port of a cloud device record with the [ClusterRecordKey], so Google holds opaque
 * values. [com.fileapex.cloud.CloudDeviceWrite] never writes the plain ones.
 */
object CloudRecordSeal {
    const val FIELD_NAME = "sealedName"
    const val FIELD_NET = "sealedNet"
    private const val TABLE = "cloud_device"

    fun outgoing(record: CloudDeviceRecord): CloudDeviceRecord {
        val key = ClusterRecordKeys.ensure() ?: return record
        return record.copy(sealed = sealName(key, record.deviceId, record.deviceName) + sealNet(key, record.deviceId, record.lastKnownIp, record.port))
    }

    fun outgoing(presence: CloudDevicePresence): CloudDevicePresence {
        val key = ClusterRecordKeys.ensure() ?: return presence
        return presence.copy(sealed = sealNet(key, presence.deviceId, presence.lastKnownIp, presence.port))
    }

    /** The sealed fields to write for an explicit rename. */
    fun forRename(deviceId: String, name: String): Map<String, String> =
        ClusterRecordKeys.ensure()?.let { sealName(it, deviceId, name) }.orEmpty()

    /** The record with its name, address and port read from the sealed fields when this device holds the key. */
    fun open(record: CloudDeviceRecord): CloudDeviceRecord {
        val key = ClusterRecordKeys.current() ?: return record
        val sealer = key.sealer()
        val name = record.sealed[FIELD_NAME]?.let { openValue(sealer, key, record.deviceId, "name", it) }
        val net = record.sealed[FIELD_NET]?.let { openValue(sealer, key, record.deviceId, "net", it) }
        val split = net?.lastIndexOf('|') ?: -1
        return record.copy(
            deviceName = name ?: record.deviceName,
            lastKnownIp = if (split > 0) net!!.substring(0, split) else record.lastKnownIp,
            port = if (split > 0) net!!.substring(split + 1).toIntOrNull() ?: record.port else record.port
        )
    }

    private fun sealName(key: ClusterRecordKey, deviceId: String, name: String) =
        mapOf(FIELD_NAME to seal(key, deviceId, "name", name))

    private fun sealNet(key: ClusterRecordKey, deviceId: String, ip: String, port: Int) =
        mapOf(FIELD_NET to seal(key, deviceId, "net", "$ip|$port"))

    private fun seal(key: ClusterRecordKey, deviceId: String, column: String, plain: String): String =
        "${key.id}.${key.sealer().seal(TABLE, "$deviceId.$column", plain)}"

    private fun openValue(sealer: FieldSealer, key: ClusterRecordKey, deviceId: String, column: String, value: String): String? {
        if (!value.startsWith("${key.id}.")) return null
        return sealer.open(TABLE, "$deviceId.$column", value.removePrefix("${key.id}."))
    }
}
