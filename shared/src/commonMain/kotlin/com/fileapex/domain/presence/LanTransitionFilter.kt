package com.fileapex.domain.presence

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock

/**
 * Decides which Wi‑Fi/Ethernet callbacks are real LAN transitions. A network appearing or going away,
 * becoming validated, or getting a different IPv4 address counts. Repeated capability updates (screen on,
 * signal strength, bandwidth estimates) do not, so they no longer start a full revalidation.
 */
internal class LanTransitionFilter {
    private val monitor = Lock()
    private val validated = HashMap<String, Boolean>()
    private val addresses = HashMap<String, Set<String>>()

    fun onAvailable(network: String): Boolean {
        monitor.withLock {
            validated.remove(network)
            addresses.remove(network)
            return true
        }
    }

    fun onLost(network: String): Boolean {
        monitor.withLock {
            validated.remove(network)
            addresses.remove(network)
            return true
        }
    }

    fun onCapabilities(network: String, validated: Boolean): Boolean {
        monitor.withLock {
            val previous = this.validated.put(network, validated)
            return previous == false && validated
        }
    }

    fun onLinkAddresses(network: String, ipv4: Set<String>): Boolean {
        monitor.withLock {
            val previous = addresses.put(network, ipv4)
            return previous != null && previous != ipv4
        }
    }
}
