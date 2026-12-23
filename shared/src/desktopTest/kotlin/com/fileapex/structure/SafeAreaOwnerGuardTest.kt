package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App pads the whole screen by the safe area. The home scaffold inside it must add none of its own: on the iPhone it took the
 * status bar height a second time after a switch to Flux Glass and left an empty band on top until the next start.
 */
class SafeAreaOwnerGuardTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun onlyTheAppFramePadsTheSafeArea() {
        val app = File(root, "composeApp/src/commonMain/kotlin/com/fileapex/App.kt").readText()
        assertTrue("App pads the safe area", app.contains(".safeDrawingPadding()"))
        val scaffold = File(root, "shared/src/commonMain/kotlin/com/fileapex/ui/adaptive/ThemeNavContainer.kt").readText()
        assertTrue("the home scaffold adds no insets", Regex("""contentWindowInsets\s*=\s*WindowInsets\(0\.dp\)""").containsMatchIn(scaffold))
    }
}
