package com.fileapex.push

import com.fileapex.data.settings.PushSettings
import com.fileapex.notice.MapKvStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The iPhone's side: which paired devices get its push address, and that they lose it again. */
class PushAddressSharingTest {
    private val own = PushAddress("ab".repeat(32))
    private val settings = PushSettings(MapKvStore())
    private var address: PushAddress? = own
    private var online = setOf("mac", "honor")
    private var members = setOf("mac", "honor")
    private var answers: (String) -> Boolean? = { true }
    private var now = 0L
    private val sent = mutableListOf<Pair<String, PushAddress>>()
    private val sharing = PushAddressSharing(settings, { address }, { online }, { members }, { id, message -> sent += id to message; answers(id) }, { now })

    private fun round() = runBlocking { sharing.syncOnce() }.let { sent.toList().also { sent.clear() } }

    @Test fun everyOnlineDeviceGetsTheAddressOnce() {
        assertEquals(setOf("mac" to own, "honor" to own), round().toSet())
        assertEquals(emptyList<Any>(), round())
    }

    @Test fun nothingIsSentBeforeAppleGaveAnAddress() {
        address = null
        assertEquals(emptyList<Any>(), round())
    }

    /** Nobody holds an address yet, so there is nothing to take back. */
    @Test fun anIphoneWithNotificationsOffFromTheStartSaysNothing() {
        address = PushAddress()
        assertEquals(emptyList<Any>(), round())
    }

    @Test fun aNewAddressReplacesTheOldOne() {
        round()
        address = PushAddress("cd".repeat(32))
        assertEquals(listOf("cd".repeat(32)), round().map { it.second.token }.distinct())
    }

    /** The other device may have been reset meanwhile, so it is told again when it comes back. */
    @Test fun aDeviceThatWasAwayIsToldAgain() {
        round()
        online = setOf("mac"); round()
        online = setOf("mac", "honor")
        assertEquals(listOf("honor" to own), round())
    }

    @Test fun turningNotificationsOffInTheIphonesSettingsTakesTheAddressBackAlsoFromADeviceThatIsAwayNow() {
        round()
        address = PushAddress()
        online = setOf("mac")
        assertEquals(listOf("mac" to PushAddress()), round())
        assertEquals(emptyList<Any>(), round())
        online = setOf("mac", "honor")
        assertEquals(listOf("honor" to PushAddress()), round())
    }

    @Test fun aDeviceThatIsNoMemberGetsNothing() {
        members = setOf("mac")
        assertEquals(listOf("mac" to own), round())
    }

    @Test fun aDeviceThatDoesNotAnswerIsNotAskedEveryMinute() {
        online = setOf("mac")
        answers = { false }
        assertEquals(1, round().size)
        now += 30_000
        assertEquals(0, round().size)
        now += 60_000
        answers = { true }
        assertEquals(1, round().size)
    }

    @Test fun withoutADirectPinnedRouteItIsTriedAgainAndNotCountedAsAFailure() {
        online = setOf("mac")
        answers = { null }
        round()
        answers = { true }
        assertEquals(1, round().size)
    }

    @Test fun aStoredAddressIsCheckedAndForgottenWithItsDevice() {
        settings.putPeer("iphone", own)
        assertEquals(own, settings.peer("iphone"))
        settings.putPeer("iphone", PushAddress("../../x"))
        assertEquals("a bad address changes nothing", own, settings.peer("iphone"))
        settings.putPeer("iphone", PushAddress())
        assertNull(settings.peer("iphone"))
        settings.putPeer("iphone", own)
        settings.forgetPeer("iphone")
        assertNull(settings.peer("iphone"))
    }

    @Test fun whatIsStoredSurvivesARestartAndNotAReset() {
        val store = MapKvStore()
        PushSettings(store).apply { putPeer("iphone", own.copy(sandbox = true)); setHolders(setOf("mac")) }
        val again = PushSettings(store)
        assertEquals(own.copy(sandbox = true), again.peer("iphone"))
        assertEquals(setOf("mac"), again.holders())
        store.clear()
        assertNull(again.peer("iphone"))
    }

    @Test fun aDevelopmentBuildIsToldApartByItsProfile() {
        assertTrue(profileUsesPushSandbox("x<key>aps-environment</key>\n\t<string>development</string>"))
        assertFalse(profileUsesPushSandbox("<key>aps-environment</key><string>production</string>"))
        assertFalse(profileUsesPushSandbox(""))
    }
}
