package com.fileapex.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Browse PIN is compared in constant time, and a peer that keeps guessing wrong is locked out. */
class PeerPinGateTest {
    private val minute = 60_000L
    private val window = 5 * minute
    private val a = "peer-a"
    private val b = "peer-b"

    private fun gate() = PeerPinGate(limit = 5, windowMs = window)

    private fun PeerPinGate.ask(
        provided: String, peer: String = a, now: Long = 0L, expected: String = "4821", required: Boolean = true, lockout: Boolean = true
    ) = check(required, lockout, expected, provided, peer, now)

    @Test fun withNoPinRequiredEverythingPassesAndNothingIsCounted() {
        val g = gate()
        repeat(50) { assertEquals(PeerPinGate.Verdict.Accepted, g.ask("wrong", required = false)) }
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821"))
    }

    @Test fun theRightPinIsAcceptedAndAWrongOneIsRefused() {
        val g = gate()
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821"))
        assertEquals(PeerPinGate.Verdict.Required, g.ask("4822"))
        assertEquals(PeerPinGate.Verdict.Required, g.ask("482"))
        assertEquals(PeerPinGate.Verdict.Required, g.ask("48210"))
    }

    @Test fun aBlankConfiguredPinNeverAcceptsAnything() {
        val g = gate()
        assertEquals(PeerPinGate.Verdict.Required, g.ask("", expected = ""))
        assertEquals(PeerPinGate.Verdict.Required, g.ask("anything", expected = ""))
    }

    @Test fun aRequestWithoutAPinIsNotAGuess() {
        val g = gate()
        repeat(100) { assertEquals(PeerPinGate.Verdict.Required, g.ask("")) }
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821"))
    }

    @Test fun afterFiveWrongGuessesEvenTheRightPinIsRefusedForTheWindow() {
        val g = gate()
        repeat(5) { assertEquals(PeerPinGate.Verdict.Required, g.ask("0000", now = it * 1_000L)) }
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", now = 10_000L))
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("1111", now = 11_000L))
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", now = window - 1_000L))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = window + 5_000L))
    }

    @Test fun oneLockedPeerDoesNotLockAnother() {
        val g = gate()
        repeat(6) { g.ask("0000", peer = a, now = it.toLong()) }
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", peer = a, now = 100L))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", peer = b, now = 100L))
    }

    @Test fun aRightPinClearsEarlierMistakes() {
        val g = gate()
        repeat(4) { g.ask("0000", now = it.toLong()) }
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = 10L))
        repeat(4) { g.ask("0000", now = 20L + it) }
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = 30L))
    }

    @Test fun theLimitIsFiveGuessesBeforeTheNextOneIsRefused() {
        val g = gate()
        repeat(4) { assertEquals(PeerPinGate.Verdict.Required, g.ask("0000", now = it.toLong())) }
        assertEquals(PeerPinGate.Verdict.Required, g.ask("0000", now = 5L))
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("0000", now = 6L))
    }

    @Test fun withLockoutOffNobodyIsEverLockedOutButTheCompareStaysExact() {
        val g = gate()
        repeat(200) { assertEquals(PeerPinGate.Verdict.Required, g.ask("0000", now = it.toLong(), lockout = false)) }
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = 300L, lockout = false))
        assertEquals(PeerPinGate.Verdict.Required, g.ask("4822", now = 301L, lockout = false))
    }

    @Test fun turningLockoutOffLiftsAnExistingLockoutAndTurningItOnStartsClean() {
        val g = gate()
        repeat(6) { g.ask("0000", now = it.toLong()) }
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", now = 10L))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = 11L, lockout = false))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("4821", now = 12L))
    }

    @Test fun changingThePinOnTheSourceDeviceLiftsEveryLockout() {
        val g = gate()
        repeat(6) { g.ask("0000", now = it.toLong()) }
        repeat(6) { g.ask("0000", peer = b, now = it.toLong()) }
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", peer = a, now = 10L))
        assertEquals(PeerPinGate.Verdict.Locked, g.ask("4821", peer = b, now = 10L))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("9034", peer = a, now = 11L, expected = "9034"))
        assertEquals(PeerPinGate.Verdict.Accepted, g.ask("9034", peer = b, now = 11L, expected = "9034"))
    }

    @Test fun theLockoutSettingIsOffByDefaultAndKeptUntilReset() {
        val store = com.fileapex.notice.MapKvStore()
        val settings = com.fileapex.data.settings.BaseAppSettings(store)
        assertFalse(settings.pinLockoutEnabled.value)
        settings.setPinLockoutEnabled(true)
        assertTrue(settings.pinLockoutEnabled.value)
        assertTrue(com.fileapex.data.settings.BaseAppSettings(store).pinLockoutEnabled.value)
        settings.resetToDefaults()
        assertFalse(settings.pinLockoutEnabled.value)
    }

    @Test fun theServerHandsTheLockoutSettingToTheGate() {
        val server = source("$network/routes/ServerPinGate.kt")
        assertTrue(server.contains("lockoutEnabled = settings.pinLockoutEnabled.value"))
    }

    @Test fun thePinPageOffersTheLockoutSwitchAndItReachesTheSetting() {
        val page = source("src/commonMain/kotlin/com/fileapex/ui/settings/SettingsPinRequiredPage.kt")
        assertTrue(page.contains("state.pinLockoutEnabled") && page.contains("onLockoutToggle"))
        val scope = source("src/commonMain/kotlin/com/fileapex/ui/SettingsPageScope.kt")
        assertTrue(scope.contains("onLockoutToggle = viewModel::setPinLockout"))
        val vm = source("src/commonMain/kotlin/com/fileapex/presentation/SettingsViewModel.kt")
        assertTrue(vm.contains("fun setPinLockout") && vm.contains("settings.setPinLockoutEnabled"))
        listOf("en", "es", "zh-rCN").forEach { locale ->
            val xml = source("src/commonMain/composeResources/files/i18n/$locale.xml")
            assertTrue("$locale lacks pin_lockout", xml.contains("name=\"pin_lockout\"") && xml.contains("name=\"pin_lockout_desc\""))
        }
    }

    private fun source(path: String): String =
        (File(path).takeIf { it.isFile } ?: File("shared/$path").takeIf { it.isFile } ?: File("../$path")).readText()

    private val network = "src/commonMain/kotlin/com/fileapex/network"

    @Test fun theGateComparesInConstantTime() {
        val gate = source("$network/PeerPinGate.kt")
        assertTrue(gate.contains("MessageDigest.isEqual"))
        assertFalse(Regex("""provided\s*==\s*expected|expected\s*==\s*provided""").containsMatchIn(gate))
    }

    @Test fun noRouteComparesThePinItselfOrSkipsTheGate() {
        val files = File(File("src/commonMain/kotlin/com/fileapex/network").takeIf { it.isDirectory } ?: File("shared/$network"), "routes")
            .listFiles { f -> f.extension == "kt" }!!.toList()
        val offenders = files.filter { it.readText().contains("isPeerPinAccepted") }.map { it.name }
        assertEquals("these still use the old PIN check: $offenders", emptyList<String>(), offenders)
    }

    @Test fun theServerKeysTheLockoutOnTheProvenPeerNotOnTheSplicedLoopbackAddress() {
        val server = source("$network/routes/ServerPinGate.kt")
        val body = server.substringAfter("fun FileApexServer.pinKey")
        assertTrue(body.indexOf("authenticatedPeerId(call)") in 0 until body.indexOf("remoteAddress"))
        assertTrue(body.contains("remoteIp"))
    }

    @Test fun aLockedOutPeerIsToldSoWhenItChecksAPin() {
        val client = source("$network/FileApexClient.kt")
        val verify = client.substringAfter("suspend fun verifyPin").substringBefore("rememberSessionPin")
        assertTrue(verify.contains("429") && verify.contains("pin_locked_out"))
        listOf("en", "es", "zh-rCN").forEach { locale ->
            assertTrue("$locale lacks pin_locked_out", source("src/commonMain/composeResources/files/i18n/$locale.xml").contains("name=\"pin_locked_out\""))
        }
    }
}
