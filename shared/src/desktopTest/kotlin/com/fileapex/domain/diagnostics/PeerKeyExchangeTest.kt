package com.fileapex.domain.diagnostics

import com.fileapex.i18n.AppI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerKeyExchangeTest {
    private fun app(version: String, source: String = "github") = AppDiagnostics(versionName = version, source = source)

    @Test
    fun aCurrentDesktopOrDockerPeerSupportsTheStrongerHybrid() {
        listOf("Mac", "Windows", "Linux").forEach {
            assertEquals(it, AppI18n.t("key_exchange_pq_1024"), PeerKeyExchange.summary(app("0.22.1"), it))
        }
        assertEquals(AppI18n.t("key_exchange_pq_1024"), PeerKeyExchange.summary(app("0.22.1", "docker"), ""))
    }

    @Test
    fun aCurrentAndroidPeerIsCappedAtTheSmallerHybrid() {
        assertEquals(AppI18n.t("key_exchange_pq_768"), PeerKeyExchange.summary(app("0.22.1", "play"), "Android"))
    }

    @Test
    fun anIphoneShowsWhatItsSystemVersionCanDo() {
        fun shown(system: String) = PeerKeyExchange.summary(app("0.24.4", "appstore"), "iOS", system)
        assertEquals(AppI18n.t("key_exchange_pq_768"), shown("Version 27.2 (Build 24B8117)"))
        assertEquals(AppI18n.t("key_exchange_pq_768"), shown("Version 26.0 (Build 23A341)"))
        assertEquals(AppI18n.t("key_exchange_classical"), shown("Version 18.6 (Build 22G86)"))
        assertEquals(AppI18n.t("key_exchange_classical"), shown("Version 15.0 (Build 19A339)"))
        assertEquals("-", shown(""))
        assertNotEquals("key_exchange_classical", AppI18n.t("key_exchange_classical"))
    }

    @Test
    fun aPeerBelowTheMinimumVersionIsToldToUpdate() {
        assertEquals(AppI18n.t("key_exchange_update", "0.22.1"), PeerKeyExchange.summary(app("0.21.17"), "Android"))
    }

    @Test
    fun anUnknownVersionShowsADash() {
        assertEquals("-", PeerKeyExchange.summary(AppDiagnostics(), "Mac"))
    }

    @Test
    fun theRowIsAnAdvancedFieldThatShowsWhenTurnedOn() {
        assertTrue(DeviceDetailsFieldId.KeyExchange in DeviceDetailsFieldId.advancedFields)
        val on = DeviceDetailsDisplayPreferences(DeviceDetailsFieldId.entries.map { DeviceDetailsFieldPreference(it.name, true) })
        val snapshot = PeerDeviceDiagnostics(collectedAtEpochMs = 1, platform = "Mac", app = app("0.22.1"))
        val row = DeviceDiagnosticsFormatter.detailFieldRows(snapshot, on).single { it.field == DeviceDetailsFieldId.KeyExchange }
        assertEquals(AppI18n.t("key_exchange_pq_1024"), row.value)
    }

    @Test
    fun theTextIsTranslated() {
        assertNotEquals("key_exchange_pq_1024", AppI18n.t("key_exchange_pq_1024"))
        assertNotEquals("field_KeyExchange", AppI18n.t("field_KeyExchange"))
    }
}
