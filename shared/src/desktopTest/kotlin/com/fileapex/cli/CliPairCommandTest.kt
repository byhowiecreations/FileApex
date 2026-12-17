package com.fileapex.cli

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.domain.pairing.HostPairingBroadcastState
import com.fileapex.domain.pairing.JoinedHost
import com.fileapex.domain.pairing.JoinerCheck
import com.fileapex.domain.pairing.PairedJoiner
import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingConfirmationBoard
import com.fileapex.domain.pairing.PairingPayload
import com.fileapex.domain.pairing.PairingPayloadFactory
import com.fileapex.domain.pairing.PendingJoin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `fileapex pair` opens this device for a joiner and `fileapex pair join` joins one, with the network and database as fakes. */
class CliPairCommandTest {
    private val lines = mutableListOf<String>()
    private val board = PairingConfirmationBoard()
    private val paired = MutableSharedFlow<PairedJoiner>(extraBufferCapacity = 4)
    private val payload = PairingPayloadFactory.create("fx-host", "Studio", "192.168.1.20", 27064, "", tlsPin = "pin", tlsPort = 27065, pairingSecret = "ab".repeat(16))
    private var hostActive = true
    private var started: PairingPayload? = null
    private var stops = 0
    private var joinedWith: Pair<PairingPayload, String?>? = null
    private var peers = emptyList<PairingBeacon>()
    private var joinFails: Throwable? = null

    private fun command() = CliPairCommand(board, { lines += it }, ports())

    private fun ports() = CliPairCommand.Ports(
            buildPayload = { payload },
            startHost = { started = it },
            stopHost = { stops++ },
            tickHost = { HostPairingBroadcastState(active = hostActive, timedOut = !hostActive, remainingLabel = "0:42") },
            hostPaired = paired,
            peers = { peers },
            startDiscovery = {},
            stopDiscovery = {},
            join = { p, pin ->
                joinedWith = p to pin
                joinFails?.let { throw it }
                JoinedHost(PairedDeviceEntity(deviceId = p.deviceId, deviceName = p.deviceName, lastKnownIp = p.host, port = p.port, publicKeyHash = "", rootPath = ""), emptySet(), p.host, p.port)
            },
            settle = {},
            pollMs = 10L,
            discoverMs = 200L
        )

    @Test
    fun theHostPrintsItsLinkAndReportsTheDeviceThatPaired() = runBlocking {
        val result = async { command().run(listOf("pair")) }
        while (started == null) delay(5)
        paired.emit(PairedJoiner("fx-phone", "Phone"))

        assertEquals(0, result.await())
        val text = lines.joinToString("\n")
        assertTrue(text, text.contains("Studio") && text.contains(payload.toQrText()))
        assertTrue(text, text.contains("Paired with Phone"))
        assertEquals(1, stops)
    }

    @Test
    fun aRequestThatArrivesIsShownWithTheCodeToAccept() = runBlocking {
        val result = async { command().run(listOf("pair")) }
        while (started == null) delay(5)
        val asked = launch { board.askHost(PendingJoin("fx-phone", "Phone", "862 634"), 5_000L) }
        while (lines.none { it.contains("862 634") }) delay(5)
        board.decideHost(true)
        asked.join()
        paired.emit(PairedJoiner("fx-phone", "Phone"))

        assertEquals(0, result.await())
        assertTrue(lines.joinToString("\n"), lines.any { it.contains("fileapex accept") })
    }

    @Test
    fun nobodyJoiningBeforeTheTimeLimitEndsWithAMessageAndAFailureCode() = runBlocking {
        hostActive = false

        assertEquals(1, command().run(listOf("pair")))

        assertTrue(lines.joinToString("\n"), lines.any { it.contains("nobody joined", ignoreCase = true) })
        assertEquals(1, stops)
    }

    @Test
    fun withoutALanAddressTheHostSaysSo() = runBlocking {
        val noLan = CliPairCommand(board, { lines += it }, CliPairCommand.Ports(buildPayload = { null }, startHost = { started = it }, stopHost = {}, tickHost = { HostPairingBroadcastState() }, hostPaired = paired, peers = { emptyList() }, startDiscovery = {}, stopDiscovery = {}, join = { _, _ -> error("no") }, settle = {}))

        assertEquals(1, noLan.run(listOf("pair")))

        assertEquals(null, started)
        assertTrue(lines.joinToString("\n"), lines.any { it.contains("network", ignoreCase = true) })
    }

    @Test
    fun joiningWithALinkPairsDirectlyAndPassesThePin() = runBlocking {
        assertEquals(0, command().run(listOf("pair", "join", payload.toQrText(), "--pin", "1234")))

        assertEquals("fx-host", joinedWith!!.first.deviceId)
        assertEquals("1234", joinedWith!!.second)
        assertTrue(lines.joinToString("\n"), lines.any { it.contains("Paired with Studio") })
    }

    @Test
    fun joiningByNameFindsTheDeviceOnTheLanAndShowsTheCodeToCompare() = runBlocking {
        peers = listOf(PairingBeacon("Studio", "192.168.1.20", 27064, 1L, deviceId = "fx-host", tlsPin = "pin", tlsPort = 27065))
        val sas = CliPairCommand(board, { lines += it }, ports().copy(join = { p, _ ->
            board.askJoiner(JoinerCheck(p.deviceName, "123 456"), 5_000L)
            JoinedHost(PairedDeviceEntity(deviceId = p.deviceId, deviceName = p.deviceName, lastKnownIp = p.host, port = p.port, publicKeyHash = "", rootPath = ""), emptySet(), p.host, p.port)
        }))
        val result = async { sas.run(listOf("pair", "join", "studio")) }
        while (board.joinerCheck.value == null) delay(5)
        while (lines.none { it.contains("123 456") }) delay(5)
        board.decideJoiner(true)

        assertEquals(0, result.await())
        assertTrue(lines.joinToString("\n"), lines.any { it.contains("fileapex accept") })
    }

    @Test
    fun aNameNobodyAnswersToListsWhatWasFound() = runBlocking {
        peers = listOf(PairingBeacon("Laptop", "192.168.1.30", 27064, 1L, deviceId = "fx-laptop"))

        assertEquals(1, command().run(listOf("pair", "join", "studio")))

        val text = lines.joinToString("\n")
        assertTrue(text, text.contains("No device named studio") && text.contains("Laptop"))
        assertEquals(null, joinedWith)
    }

    @Test
    fun aFailedPairingIsReportedAndFails() = runBlocking {
        joinFails = IllegalStateException("The other device declined.")

        assertEquals(1, command().run(listOf("pair", "join", payload.toQrText())))

        assertTrue(lines.joinToString("\n"), lines.any { it.contains("declined") })
    }

    @Test
    fun joinWithNothingToJoinShowsUsage() = runBlocking {
        assertEquals(2, command().run(listOf("pair", "join")))
    }
}
