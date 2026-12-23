package com.fileapex.data.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AppleAppSettingsTest {
    @Test fun settingsOpenOnceAndKeepAWrittenValueSealed() {
        val settings = createAppSettings()
        assertSame(settings, createAppSettings())
        settings.friends.setPinnedKeys("alpha,beta")
        assertEquals("alpha,beta", settings.friends.pinnedKeys())
        val raw = AppleSettingsKvStore("com.fileapex.settings")
        val stored = raw.keys("").filter { raw.getString(it, "").contains("alpha") }
        assertTrue(stored.isEmpty(), "a settings value is stored in plain text")
        settings.friends.setPinnedKeys("")
    }

    @Test fun theDatabaseFieldKeyIsCreatedOnceAndKept() {
        val settings = createAppSettings()
        val first = settings.localKeys.dbFieldKeyBase64()
        assertEquals(first, settings.localKeys.dbFieldKeyBase64())
    }
}
