package com.fileapex.domain.pairing

import com.fileapex.util.NetworkUtils

/**
 * The pairing advertisement as a Bonjour service. It carries the same public fields as the multicast [PairingBeacon];
 * the address comes from the resolved service, not from the record. Like the beacon it holds no secret.
 */
object PairingBonjour {
    /** Trailing dot as Android's NsdManager wants it; Apple and JmDNS take it with or without. */
    const val SERVICE_TYPE = "_fileapex-pair._tcp."
    const val NAME_PREFIX = "FileApexPair-"
    private const val VERSION = "1"
    private const val MAX_ENTRY_BYTES = 255
    private const val MAX_NAME_BYTES = 200
    private const val NAME_ID_CHARS = 40

    fun serviceNameFor(deviceId: String): String = NAME_PREFIX + deviceId.trim().take(NAME_ID_CHARS)

    /** The leading part of the device id; the full id is in the record. Null for any other service name. */
    fun deviceIdFromServiceName(serviceName: String?): String? {
        val trimmed = serviceName?.trim().orEmpty()
        if (!trimmed.startsWith(NAME_PREFIX)) return null
        return trimmed.removePrefix(NAME_PREFIX).replace(Regex(" \\(\\d+\\)$"), "").substringBefore('.').trim().takeIf { it.isNotEmpty() }
    }

    fun txtFor(beacon: PairingBeacon): Map<String, String> {
        val entries = linkedMapOf(
            "v" to VERSION,
            "n" to capUtf8(beacon.deviceName, MAX_NAME_BYTES),
            "id" to beacon.deviceId,
            "pr" to if (beacon.pinRequired) "1" else "0",
            "tp" to beacon.tlsPin,
            "tport" to beacon.tlsPort.toString(),
            "ck" to if (beacon.classicalKeyExchange) "1" else "",
        )
        return entries.filter { (key, value) -> value.isNotEmpty() && key.length + 1 + value.encodeToByteArray().size <= MAX_ENTRY_BYTES }
    }

    fun beaconFrom(host: String, port: Int, txt: Map<String, String>, nowMs: Long): PairingBeacon? {
        if (txt["v"] != VERSION) return null
        val id = txt["id"]?.trim().orEmpty()
        val name = txt["n"]?.trim().orEmpty()
        if (id.isEmpty() || name.isEmpty() || host.isBlank() || port !in 1..65535) return null
        return PairingBeacon(
            deviceName = name,
            ipAddress = host,
            port = port,
            timestamp = nowMs,
            deviceId = id,
            pinRequired = txt["pr"] == "1",
            tlsPin = txt["tp"].orEmpty(),
            tlsPort = txt["tport"]?.toIntOrNull()?.takeIf { it in 0..65535 } ?: 0,
            classicalKeyExchange = txt["ck"] == "1",
        )
    }

    private fun capUtf8(text: String, maxBytes: Int): String {
        var result = text
        while (result.encodeToByteArray().size > maxBytes) result = result.dropLast(1)
        return result
    }
}

/** Who this device has seen advertising a pairing. One entry per device id however many routes reported it. */
internal class DiscoveredPairingPeers(private val localId: () -> String) {
    private class Sighting(var beacon: PairingBeacon, var lastSeenMs: Long, var viaBonjour: Boolean)

    private val seen = LinkedHashMap<String, Sighting>()

    /** A multicast beacon is repeated while the host is open, so it counts only for a short while. */
    fun sawBeacon(beacon: PairingBeacon, nowMs: Long) = record(beacon, nowMs, bonjour = false)

    /** A Bonjour service is announced once and stays until it is withdrawn, see [lost]. */
    fun sawBonjour(beacon: PairingBeacon, nowMs: Long) = record(beacon, nowMs, bonjour = true)

    /** [deviceIdPrefix] is what the service name carries, the leading part of the id. */
    fun lost(deviceIdPrefix: String) {
        seen.entries.removeAll { it.key.startsWith(deviceIdPrefix) && it.value.viaBonjour }
    }

    fun clear() = seen.clear()

    fun fresh(nowMs: Long): List<PairingBeacon> {
        val iterator = seen.entries.iterator()
        while (iterator.hasNext()) {
            val sighting = iterator.next().value
            if (!sighting.viaBonjour && nowMs - sighting.lastSeenMs > PairingBeacon.BEACON_STALE_MS) iterator.remove()
        }
        return seen.values.map { it.beacon }.sortedBy { it.deviceName.lowercase() }
    }

    private fun record(beacon: PairingBeacon, nowMs: Long, bonjour: Boolean) {
        if (beacon.deviceId == localId()) return
        if (!NetworkUtils.isUsableLanIpv4(beacon.ipAddress)) return
        val existing = seen[beacon.deviceId]
        if (existing == null) {
            seen[beacon.deviceId] = Sighting(beacon, nowMs, bonjour)
        } else {
            existing.beacon = beacon
            existing.lastSeenMs = nowMs
            existing.viaBonjour = existing.viaBonjour || bonjour
        }
    }
}
