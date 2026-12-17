package com.fileapex.cli

import com.fileapex.domain.pairing.HostPairing
import com.fileapex.domain.pairing.HostPairingBroadcastState
import com.fileapex.domain.pairing.JoinedHost
import com.fileapex.domain.pairing.LanPairingDiscovery
import com.fileapex.domain.pairing.OutboundPairing
import com.fileapex.domain.pairing.PairedJoiner
import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingConfirmationBoard
import com.fileapex.domain.pairing.PairingPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `fileapex pair` opens this device so another one can pair with it (a link for the other device, or the number both users
 * compare); `fileapex pair join <link or name> [--pin <pin>]` joins a device. Answers go through `accept` and `decline`.
 */
class CliPairCommand(
    private val board: PairingConfirmationBoard,
    private val out: (String) -> Unit,
    private val ports: Ports = Ports.live()
) {
    data class Ports(
        val buildPayload: suspend () -> PairingPayload?,
        val startHost: (PairingPayload) -> Unit,
        val stopHost: () -> Unit,
        val tickHost: () -> HostPairingBroadcastState,
        val hostPaired: Flow<PairedJoiner>,
        val peers: () -> List<PairingBeacon>,
        val startDiscovery: () -> Unit,
        val stopDiscovery: () -> Unit,
        val join: suspend (PairingPayload, String?) -> JoinedHost,
        val settle: suspend (JoinedHost) -> Unit,
        val pollMs: Long = 250L,
        val discoverMs: Long = 15_000L
    ) {
        companion object {
            fun live() = Ports(
                buildPayload = { HostPairing.buildPayload() },
                startHost = { LanPairingDiscovery.startHost(it) },
                stopHost = { LanPairingDiscovery.stopHost() },
                tickHost = { LanPairingDiscovery.tickHost() },
                hostPaired = LanPairingDiscovery.hostPaired,
                peers = { LanPairingDiscovery.pruneStalePeers(); LanPairingDiscovery.discoveredPeers.value },
                startDiscovery = { LanPairingDiscovery.startDiscovery() },
                stopDiscovery = { LanPairingDiscovery.stopDiscovery() },
                join = { payload, pin -> OutboundPairing.complete(payload, pin) },
                settle = { OutboundPairing.settle(it) }
            )
        }
    }

    suspend fun run(args: List<String>): Int {
        val rest = args.drop(1)
        return when (rest.firstOrNull()?.lowercase()) {
            null -> host()
            "join" -> join(rest.drop(1))
            else -> usage()
        }
    }

    private fun usage(): Int {
        out("Usage: fileapex pair | fileapex pair join <link or device name> [--pin <pin>]")
        return 2
    }

    private suspend fun host(): Int {
        val payload = ports.buildPayload()
        if (payload == null) {
            out("No usable network address. Connect this device to a network and try again.")
            return 1
        }
        ports.startHost(payload)
        try {
            out("Pairing is open on ${payload.deviceName} for about a minute.")
            out("On the other device run: fileapex pair join ${payload.toQrText()}")
            out("Or choose ${payload.deviceName} in Join with Code on the other device and compare the number.")
            return coroutineScope {
                val joined = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { ports.hostPaired.first() }
                val requests = launch {
                    board.pendingJoin.filterNotNull().distinctUntilChanged().collect { CliPairingOwner.describe(it).forEach(out) }
                }
                while (!joined.isCompleted && ports.tickHost().active) delay(ports.pollMs)
                requests.cancel()
                if (joined.isCompleted) {
                    out("Paired with ${joined.await().deviceName}.")
                    0
                } else {
                    joined.cancel()
                    out("Pairing closed and nobody joined. Run fileapex pair to open it again.")
                    1
                }
            }
        } finally {
            ports.stopHost()
        }
    }

    private suspend fun join(args: List<String>): Int {
        val pinAt = args.indexOf("--pin")
        val pin = args.getOrNull(pinAt + 1)?.takeIf { pinAt >= 0 }
        val target = args.filterIndexed { index, _ -> pinAt < 0 || (index != pinAt && index != pinAt + 1) }.joinToString(" ").trim()
        if (target.isEmpty()) return usage()
        val payload = PairingPayload.parseOrNull(target) ?: findOnLan(target) ?: return 1
        return try {
            coroutineScope {
                val check = launch {
                    board.joinerCheck.filterNotNull().distinctUntilChanged().collect {
                        out("Check code with ${it.hostName}: ${it.checkCode}")
                        out("If ${it.hostName} shows the same code, run: fileapex accept <code>")
                    }
                }
                try {
                    val joined = ports.join(payload, pin)
                    out("Paired with ${joined.peer.deviceName}.")
                    withTimeoutOrNull(SETTLE_MS) { ports.settle(joined) }
                    0
                } finally {
                    check.cancel()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            out(e.message ?: "Pairing failed.")
            1
        } catch (e: java.io.IOException) {
            out(e.message ?: "Pairing failed.")
            1
        }
    }

    private suspend fun findOnLan(name: String): PairingPayload? {
        ports.startDiscovery()
        try {
            var found: PairingBeacon? = null
            withTimeoutOrNull(ports.discoverMs) {
                while (found == null) {
                    found = ports.peers().firstOrNull { it.deviceName.equals(name, ignoreCase = true) || (it.deviceId.isNotEmpty() && it.deviceId == name) }
                    if (found == null) delay(ports.pollMs)
                }
            }
            val beacon = found
            if (beacon != null) return beacon.toPairingPayload()
            val seen = ports.peers()
            out("No device named $name is open for pairing on this network.")
            if (seen.isNotEmpty()) out("Found: ${seen.joinToString { it.deviceName }}")
            return null
        } finally {
            ports.stopDiscovery()
        }
    }

    private companion object {
        const val SETTLE_MS = 60_000L
    }
}
