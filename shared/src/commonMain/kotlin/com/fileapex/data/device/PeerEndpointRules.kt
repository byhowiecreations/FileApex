package com.fileapex.data.device

import com.fileapex.data.db.DeviceDao
import com.fileapex.data.db.getAllDevicesOnce

/**
 * What may be stored as a paired peer's address. The Iroh bridge and the tailnet splice hand out loopback
 * endpoints for the duration of a call; saved as the peer's address, one pointed a pinned TLS route at the
 * local device itself.
 *
 * An address leads to one device: the pinned route is looked up by address, so a second row there would have the first
 * one's key expected of it. Only a device that proved itself takes an address from another row (a pairing, a contact
 * with its own key, its own profile); a copy someone else passed on never does.
 */
object PeerEndpointRules {
    fun isLoopbackOrUnspecified(host: String): Boolean {
        val value = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        return value == "localhost" || value == "::1" || value == "0.0.0.0" || value.startsWith("127.")
    }

    /** Whether another active row holds this address. Callers hold the roster lock. */
    suspend fun heldByAnother(deviceDao: DeviceDao, deviceId: String, ip: String, port: Int): Boolean =
        othersAt(deviceDao, deviceId, ip, port).isNotEmpty()

    /** [deviceId] proved it is at this address: every other active row lets go of it. Callers hold the roster lock. */
    suspend fun takeFromOthers(deviceDao: DeviceDao, deviceId: String, ip: String, port: Int) {
        for (row in othersAt(deviceDao, deviceId, ip, port)) deviceDao.updateEndpoint(row.deviceId, "", row.port)
    }

    private suspend fun othersAt(deviceDao: DeviceDao, deviceId: String, ip: String, port: Int) =
        RosterMerge.endpointKey(ip, port)?.let { endpoint ->
            deviceDao.getAllDevicesOnce().filter { it.deviceId != deviceId && RosterMerge.endpointKey(it.lastKnownIp, it.port) == endpoint }
        }.orEmpty()
}
