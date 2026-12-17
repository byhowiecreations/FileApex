package com.fileapex.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BulletinDeltaCursorResetTest {

    private class MapStore : SettingsKvStore {
        val map = mutableMapOf<String, Any>()
        override fun contains(key: String) = map.containsKey(key)
        override fun getBoolean(key: String, default: Boolean) = (map[key] as? Boolean) ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getString(key: String, default: String) = (map[key] as? String) ?: default
        override fun putString(key: String, value: String) { map[key] = value }
        override fun getInt(key: String, default: Int) = (map[key] as? Int) ?: default
        override fun putInt(key: String, value: Int) { map[key] = value }
        override fun getLong(key: String, default: Long) = (map[key] as? Long) ?: default
        override fun putLong(key: String, value: Long) { map[key] = value }
        override fun keys(prefix: String) = map.keys.filter { it.startsWith(prefix) }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    @Test
    fun clearingTheClusterForgetsHowFarEveryPeerWasPulledSoARejoinPullsTheHistoryAgain() {
        val store = MapStore()
        val settings = BaseAppSettings(store)
        settings.bulletin.setDeltaCursor("mac", 5_000L)
        settings.bulletin.setDeltaCursor("fold", 7_000L)
        settings.bulletin.setSeenAt(9_000L)

        settings.bulletin.clearDeltaCursors()

        assertEquals(0L, settings.bulletin.deltaCursor("mac"))
        assertEquals(0L, settings.bulletin.deltaCursor("fold"))
        assertEquals(9_000L, settings.bulletin.seenAtEpochMs.value)
    }

    @Test
    fun aDeviceCountsAsBackfilledOnceAnyPeerWasPulledAndNotAfterTheReset() {
        val settings = BaseAppSettings(MapStore())
        assertEquals(false, settings.bulletin.hasBackfilled())
        settings.bulletin.setDeltaCursor("mac", 5_000L)
        assertEquals(true, settings.bulletin.hasBackfilled())
        settings.bulletin.clearDeltaCursors()
        assertEquals(false, settings.bulletin.hasBackfilled())
    }

    @Test
    fun aPeerWhoseBoardWasEmptyLeavesTheDeviceNotBackfilled() {
        val settings = BaseAppSettings(MapStore())
        settings.bulletin.setDeltaCursor("mac", 0L)
        assertEquals(false, settings.bulletin.hasBackfilled())
    }
}
