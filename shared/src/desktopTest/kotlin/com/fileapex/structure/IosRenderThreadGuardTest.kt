package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Compose for iOS can draw on a thread of its own. That thread sits in Skia where the Kotlin collector cannot pause it, so it can
 * wait for an Objective-C lock the main thread holds while the main thread waits for the collector: the app freezes for good
 * (seen 2026-12-22 on launch). Drawing on the main thread leaves no second party.
 */
class IosRenderThreadGuardTest {
    @Test
    fun theIphoneAppDrawsOnTheMainThread() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val controller = File(root, "iosApp/src/iosMain/kotlin/com/fileapex/ios/MainViewController.kt").readText()
        assertTrue("ComposeUIViewController must be given parallelRendering = false", Regex("""parallelRendering\s*=\s*false""").containsMatchIn(controller))
    }
}
