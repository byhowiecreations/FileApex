package com.fileapex.watch

import com.fileapex.wear.link.WatchLevel
import com.fileapex.wear.link.WearLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchAnswerTest {
    @Test
    fun onlyTheBatteryLevelIsAnswered() {
        val level = WatchLevel("Pixel Watch", 76, charging = true)
        assertEquals(level, WearLink.decode(WatchLevel.serializer(), answerPhone(WearLink.LEVEL) { level }))
        assertNull(answerPhone(WearLink.BOARD) { error("must not be read") })
    }
}
