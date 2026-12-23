package com.fileapex.domain.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceDetailsCacheAppleTest {
    @Test fun whatIsWrittenIsReadBack() {
        val before = readDeviceDetailsCacheRaw()
        writeDeviceDetailsCacheRaw("{\"probe\":1}")
        assertEquals("{\"probe\":1}", readDeviceDetailsCacheRaw())
        writeDeviceDetailsCacheRaw(before.orEmpty())
    }
}
