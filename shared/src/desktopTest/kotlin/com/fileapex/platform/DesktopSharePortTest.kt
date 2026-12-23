package com.fileapex.platform

import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSharePortTest {
    @Test
    fun aMissingOrBadStoredPortMeansTheDefault() {
        assertEquals(8080, SharePortSelection.parse(null))
        assertEquals(8080, SharePortSelection.parse(""))
        assertEquals(8080, SharePortSelection.parse("abc"))
        assertEquals(8080, SharePortSelection.parse("80"))
        assertEquals(8080, SharePortSelection.parse("65535"))
        assertEquals(8080, SharePortSelection.parse("70000"))
    }

    @Test
    fun aValidStoredPortIsKept() {
        assertEquals(9090, SharePortSelection.parse(" 9090 "))
        assertEquals(1024, SharePortSelection.parse("1024"))
        assertEquals(65534, SharePortSelection.parse("65534"))
    }

    @Test
    fun theTlsPortNextToTheChosenPortIsNeverTheChosenPort() {
        assertFalse(SharePortSelection.isValid(65535))
        assertTrue(SharePortSelection.isValid(65534))
    }

    @Test
    fun aBusyPortIsReplacedByARandomOneFromTheRangeNotByItsNeighbour() {
        repeat(200) {
            val picked = SharePortSelection.drawOrNull(avoid = 8080) { true }
            assertTrue("$picked", picked != null && picked in SharePortSelection.RANDOM_RANGE)
        }
    }

    @Test
    fun aDrawNeedsTheTlsNeighbourFreeToo() {
        assertEquals(null, SharePortSelection.drawOrNull { port -> port % 2 == 0 })
        val picked = SharePortSelection.drawOrNull { port -> port % 3 != 0 }
        assertTrue(picked != null && picked % 3 != 0 && (picked + 1) % 3 != 0)
    }

    @Test
    fun aDrawNeverReturnsTheAvoidedPort() {
        repeat(300) { assertTrue(SharePortSelection.drawOrNull(avoid = 24_000) { true } != 24_000) }
    }

    @Test
    fun noFreePortIsReportedNotGuessed() {
        assertEquals(null, SharePortSelection.drawOrNull { false })
    }

    @Test
    fun aRealListenerMakesThePortBusyForTheProbe() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { held ->
            assertFalse(SharePortSelection.canBind(held.localPort, "127.0.0.1"))
        }
    }

    @Test
    fun aFreeRealPortIsBindableForTheProbe() {
        val free = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertTrue(SharePortSelection.canBind(free, "127.0.0.1"))
    }

    @Test
    fun resolveStoresAndReportsTheMoveOnlyWhenThePortChanged() {
        val stored = mutableListOf<Int>()
        val moves = mutableListOf<Pair<Int, Int>>()
        val same = SharePortSelection.resolve(8080, canBind = { true }, store = { stored += it }, moved = { a, b -> moves += a to b })
        assertEquals(8080, same)
        assertTrue(stored.isEmpty() && moves.isEmpty())

        val shifted = SharePortSelection.resolve(8080, canBind = { it != 8080 }, store = { stored += it }, moved = { a, b -> moves += a to b })
        assertTrue(shifted in SharePortSelection.RANDOM_RANGE)
        assertEquals(listOf(shifted), stored)
        assertEquals(listOf(8080 to shifted), moves)
    }

    @Test
    fun whenNothingIsFreeTheStoredPortStaysAndTheFailureIsReported() {
        val stored = mutableListOf<Int>()
        val moves = mutableListOf<Pair<Int, Int>>()
        val kept = SharePortSelection.resolve(8080, canBind = { false }, store = { stored += it }, moved = { a, b -> moves += a to b })
        assertEquals(8080, kept)
        assertTrue(stored.isEmpty() && moves.isEmpty())
    }

    private class Calls {
        val log = mutableListOf<String>()
    }

    @Test
    fun anOutOfRangeRequestChangesNothing() {
        val calls = Calls()
        val result = DesktopSharePort.apply(80, 8080, { calls.log += "bind"; true }, { calls.log += "store" }, { calls.log += "restart" })
        assertEquals(SharePortResult.Invalid, result)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun theCurrentPortAsksForNothing() {
        val calls = Calls()
        val result = DesktopSharePort.apply(8080, 8080, { calls.log += "bind"; true }, { calls.log += "store" }, { calls.log += "restart" })
        assertEquals(SharePortResult.Unchanged, result)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun aTakenPortIsRefusedWithoutStoringOrRestarting() {
        val calls = Calls()
        val result = DesktopSharePort.apply(9090, 8080, { false }, { calls.log += "store" }, { calls.log += "restart" })
        assertEquals(SharePortResult.Busy, result)
        assertTrue(calls.log.isEmpty())
    }

    @Test
    fun aFreePortIsStoredBeforeTheServerRestarts() {
        val calls = Calls()
        val result = DesktopSharePort.apply(9090, 8080, { true }, { calls.log += "store $it" }, { calls.log += "restart" })
        assertEquals(SharePortResult.Saved(9090), result)
        assertEquals(listOf("store 9090", "restart"), calls.log)
    }

    @Test
    fun aNewInstallDrawsItsPortFromTheRangeBelowTheSystemsOutgoingPorts() {
        repeat(500) {
            val port = SharePortSelection.randomPort(canBind = { true })
            assertTrue("$port", port in SharePortSelection.RANDOM_RANGE)
        }
        assertTrue(SharePortSelection.RANDOM_RANGE.first >= 10_000 && SharePortSelection.RANDOM_RANGE.last < 32_768)
    }

    @Test
    fun theDrawnPortIsDifferentOnDifferentInstalls() {
        val ports = (1..40).map { SharePortSelection.randomPort(canBind = { true }) }.toSet()
        assertTrue("got ${ports.size} distinct of 40", ports.size > 30)
    }

    @Test
    fun aDrawSkipsPortsThatCannotBeBound() {
        val refused = mutableListOf<Int>()
        val port = SharePortSelection.randomPort(canBind = { candidate -> if (refused.size < 5) { refused += candidate; false } else true })
        assertEquals(5, refused.size)
        assertTrue(port !in refused)
    }

    @Test
    fun aDrawThatFindsNothingFreeFallsBackToTheDefault() {
        assertEquals(8080, SharePortSelection.randomPort(canBind = { false }))
    }

    @Test
    fun everyInstallWithoutAStoredPortDrawsOneOnceNewOrUpdated() {
        var draws = 0
        val draw = { draws++; 24_680 }
        assertEquals(24_680, SharePortSelection.firstPortOrNull(storedPort = null, draw = draw))
        assertEquals(24_680, SharePortSelection.firstPortOrNull(storedPort = " ", draw = draw))
        assertEquals(null, SharePortSelection.firstPortOrNull(storedPort = "9090", draw = draw))
        assertEquals(null, SharePortSelection.firstPortOrNull(storedPort = "8080", draw = draw))
        assertEquals(2, draws)
    }

    @Test
    fun aPortThatFailedToBindMovesToARandomFreeOne() {
        val stored = mutableListOf<Int>()
        val moves = mutableListOf<Pair<Int, Int>>()
        val moved = SharePortSelection.relocate(8080, canBind = { it != 8080 }, store = { stored += it }, moved = { a, b -> moves += a to b })
        assertTrue(moved)
        assertTrue(stored.single() in SharePortSelection.RANDOM_RANGE)
        assertEquals(listOf(8080 to stored.single()), moves)
    }

    @Test
    fun aFailedBindWithNoFreePortNearbyChangesNothing() {
        val stored = mutableListOf<Int>()
        assertFalse(SharePortSelection.relocate(8080, canBind = { false }, store = { stored += it }, moved = { _, _ -> }))
        assertTrue(stored.isEmpty())
    }

    @Test
    fun aPortOnlyHeldByClosedConnectionsStillCountsAsFreeAfterARestart() {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            java.net.Socket("127.0.0.1", port).use { client ->
                server.accept().close()
                client.getInputStream().read()
            }
        }
        assertTrue(SharePortSelection.canBind(port, "127.0.0.1"))
    }
}
