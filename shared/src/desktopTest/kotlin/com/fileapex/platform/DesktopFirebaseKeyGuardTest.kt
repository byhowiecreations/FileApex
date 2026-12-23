package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Google accepts the key in google-services.json only from the Android app. A desktop build that took it packaged fine
 * and then answered every sign-in with 403, so a missing desktop key has to stop the build instead.
 */
class DesktopFirebaseKeyGuardTest {
    private val build = File("build.gradle.kts").readText()

    private fun block(start: String): String {
        assertTrue("build.gradle.kts has no '$start'", start in build)
        return build.substringAfter(start).substringBefore("\n}\n")
    }

    @Test
    fun theDesktopKeyNeverFallsBackToTheAndroidKey() {
        val lookup = build.substringAfter("fun org.gradle.api.Project.desktopFirebaseApiKey()", "").substringBefore("\n\n")
        assertTrue("the lookup must read fileapex.firebase.desktop.api.key", "fileapex.firebase.desktop.api.key" in lookup)
        assertFalse("GoogleServices" in lookup)
        assertFalse("\"fileapex.firebase.api.key\"" in lookup)
    }

    @Test
    fun aChangedKeyWritesTheDesktopConfigAgain() {
        val inputs = block("val generateDesktopCloudConfig =").substringBefore("doLast")
        assertTrue("the key must be a task input", Regex("""inputs\.property\("firebaseApiKey", \w+\)""").containsMatchIn(inputs))
    }

    @Test
    fun aConfiguredCheckoutWithoutTheDesktopKeyStopsTheBuild() {
        val action = block("val generateDesktopCloudConfig =").substringAfter("doLast")
        assertTrue("requireDesktopFirebaseApiKey(" in action)
        assertTrue("error(" in block("fun org.gradle.api.Project.requireDesktopFirebaseApiKey("))
    }
}
