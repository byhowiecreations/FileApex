package com.fileapex.wear

import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.WatchBatteryDiagnostics
import com.fileapex.presentation.devices.watchBatteryItems
import com.fileapex.wear.link.WatchLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WatchLevelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun everyWatchReportsUnderItsOwnName() = runBlocking {
        val found = WatchLevels.collect(listOf("n1" to "Node one", "n2" to "Node two")) { id ->
            if (id == "n1") WatchLevel("moto watch ultra", 76, charging = true) else WatchLevel("", 40, charging = false, lowPower = true)
        }
        assertEquals(
            listOf(
                WatchBatteryDiagnostics("moto watch ultra", 76, "Charging"),
                WatchBatteryDiagnostics("Node two", 40, "Discharging", lowPowerMode = true)
            ),
            found
        )
    }

    @Test
    fun aSilentWatchIsNamedWithoutALevelAndHoldsUpNobody() = runBlocking {
        val started = System.nanoTime()
        val found = WatchLevels.collect(listOf("n1" to "Quiet", "n2" to "Awake"), timeoutMs = 100) { id ->
            if (id == "n1") awaitCancellation() else WatchLevel("Awake", 50, charging = false)
        }
        assertEquals(listOf(null, 50), found.map { it.levelPercent })
        assertEquals("Quiet", found.first().name)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
    }

    @Test
    fun nonsenseFromAWatchIsNotShownAsALevel() = runBlocking {
        val found = WatchLevels.collect(listOf("n1" to "W")) { WatchLevel("A\nB" + "x".repeat(300), 900, charging = false) }.single()
        assertEquals(null, found.levelPercent)
        assertTrue(found.name.length <= 40 && '\n' !in found.name)
    }

    @Test
    fun cancellingTheCheckIsPassedOn() = runBlocking {
        try {
            WatchLevels.collect(listOf("n1" to "W")) { throw CancellationException("stop") }
            fail("cancellation was swallowed")
        } catch (expected: CancellationException) {
            assertEquals("stop", expected.message)
        }
    }

    @Test
    fun olderAndNewerVersionsUnderstandEachOther() {
        val old = json.decodeFromString(BatteryDiagnostics.serializer(), """{"levelPercent":55,"chargingState":"USB"}""")
        assertEquals(BatteryDiagnostics(55, "USB"), old)
        val sent = BatteryDiagnostics(55, "USB", watches = listOf(WatchBatteryDiagnostics("Watch", 76, "Charging")))
        assertEquals(sent, json.decodeFromString(BatteryDiagnostics.serializer(), json.encodeToString(BatteryDiagnostics.serializer(), sent)))
    }

    @Test
    fun theListShowsTheWatchesOfAPhoneAsTheirOwnLines() {
        val battery = BatteryDiagnostics(55, watches = listOf(WatchBatteryDiagnostics("moto watch ultra", 76, "Charging"), WatchBatteryDiagnostics("Old", null)))
        val items = watchBatteryItems("phone1", battery)
        assertEquals(listOf("moto watch ultra", "Old"), items.map { it.deviceName })
        assertEquals(listOf(76, null), items.map { it.levelPercent })
        assertEquals(2, items.map { it.deviceId }.toSet().size)
        assertTrue(items.all { it.online })
        assertEquals(emptyList<Any>(), watchBatteryItems("phone1", null))
    }

    @Test
    fun aPairedDeviceCannotFloodTheList() {
        val battery = BatteryDiagnostics(watches = List(500) { WatchBatteryDiagnostics("w\n" + "x".repeat(900), 4_000) })
        val items = watchBatteryItems("phone1", battery)
        assertTrue(items.size <= 8)
        assertTrue(items.all { it.deviceName.length <= 40 && '\n' !in it.deviceName && it.levelPercent == null })
    }
}
