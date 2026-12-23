package com.fileapex.platform

import com.fileapex.cloud.currentPlatformLabel
import kotlin.test.Test
import kotlin.test.assertEquals

class AppleInstallSourceTest {
    @Test fun anIphoneSaysItCameFromTheAppStore() {
        val expected = if (currentPlatformLabel() == "iOS") "appstore" else "github"
        assertEquals(expected, collectAppDiagnostics().source)
        assertEquals(expected, collectPlatformDeviceSummary().app.source)
    }
}
