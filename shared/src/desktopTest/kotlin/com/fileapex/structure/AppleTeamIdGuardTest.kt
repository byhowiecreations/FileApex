package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Apple team id names the owner's account, so the iPhone sources take it from FILEAPEX_IOS_TEAM and never spell it. */
class AppleTeamIdGuardTest {
    private val sources = File("../iosApp").walkTopDown().onEnter { it.name != "build" && it.name != "xcuserdata" }
        .filter { it.isFile && it.extension in setOf("pbxproj", "sh", "plist", "entitlements", "xcconfig", "swift", "kts") }.toList()

    @Test
    fun noTeamIdIsWrittenInTheIphoneSources() {
        assertTrue("no iPhone sources found", sources.any { it.extension == "pbxproj" })
        val literal = Regex("""(DEVELOPMENT_TEAM|DevelopmentTeam|FILEAPEX_IOS_TEAM)\s*=\s*"?[A-Z0-9]{10}\b""")
        assertEquals(emptyList<String>(), sources.filter { literal.containsMatchIn(it.readText()) }.map { it.name })
    }
}
