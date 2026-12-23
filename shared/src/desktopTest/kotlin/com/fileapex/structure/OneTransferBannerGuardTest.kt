package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The phone shell draws the transfer banner; a second one around it showed every transfer twice. */
class OneTransferBannerGuardTest {
    private val calls = Regex("""(?<!fun )\bLiveTransferBanner\(""")

    @Test
    fun `the phone shell draws the banner once and nothing around it draws another`() {
        val shell = File("src/commonMain/kotlin/com/fileapex/ui/adaptive/CompactPrimaryShell.kt").readText()
        assertEquals(1, calls.findAll(shell).count())
        assertFalse(calls.containsMatchIn(File("../composeApp/src/commonMain/kotlin/com/fileapex/App.kt").readText()))
    }
}
