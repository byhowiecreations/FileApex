package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App pads the whole screen by the safe area, so every screen inside it uses FileApexScaffold, which adds none. On the iPhone a Scaffold with the default
 * insets forgets on recomposition that they were already taken, and leaves an empty band at the top and the bottom.
 */
class SafeAreaOwnerGuardTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun onlyTheAppFramePadsTheSafeArea() {
        val app = File(root, "composeApp/src/commonMain/kotlin/com/fileapex/App.kt").readText()
        assertTrue("App pads the safe area", app.contains(".safeDrawingPadding()"))
        val sources = listOf("shared/src/commonMain", "composeApp/src/commonMain")
            .flatMap { File(root, it).walkTopDown().filter { file -> file.extension == "kt" } }
        val users = sources.filter { Regex("""(?<![\w.])Scaffold\(""").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals("every other screen uses FileApexScaffold", listOf("FileApexScaffold.kt"), users)
        val owner = sources.single { it.name == "FileApexScaffold.kt" }.readText()
        assertTrue("it adds no insets", owner.contains("contentWindowInsets = WindowInsets(0.dp)"))
    }
}
