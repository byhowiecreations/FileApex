package com.fileapex.data.settings

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppleSettingsStoreTest {
    private val suite = "com.fileapex.test.settings"
    private val store = AppleSettingsKvStore(suite)

    @AfterTest fun clean() = store.clear()

    @Test fun everyTypeRoundTripsAndDefaultsApplyWhenMissing() {
        assertEquals(7, store.getInt("i", 7))
        store.putBoolean("b", true); store.putInt("i", -3); store.putLong("l", 5_000_000_000L); store.putString("s", "hello")
        assertTrue(store.getBoolean("b", false)); assertEquals(-3, store.getInt("i", 0))
        assertEquals(5_000_000_000L, store.getLong("l", 0)); assertEquals("hello", store.getString("s", ""))
        assertTrue(store.contains("s")); assertFalse(store.contains("nope"))
    }

    @Test fun keysFilterByPrefixAndRemoveWorks() {
        store.putString("a.1", "x"); store.putString("a.2", "y"); store.putString("b.1", "z")
        assertEquals(listOf("a.1", "a.2"), store.keys("a.").sorted())
        store.remove("a.1")
        assertFalse(store.contains("a.1"))
    }

    @Test fun clearRemovesEverythingOfThisSuiteOnly() {
        store.putString("k", "v")
        val other = AppleSettingsKvStore("$suite.other")
        other.putString("k", "other")
        store.clear()
        assertFalse(store.contains("k"))
        assertEquals("other", other.getString("k", ""))
        other.clear()
    }

    @Test fun aStoredIntIsNotReadAsAString() {
        store.putInt("n", 12)
        assertEquals("", store.getString("n", ""))
    }
}
