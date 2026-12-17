package com.fileapex.cli

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The CLI prints what the user asked for (a pairing link with its address, device lists); only the app's logs are redacted. */
class CliOutputUnredactedGuardTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    @Test
    fun theCommandLineClientDoesNotRedactItsOwnOutput() {
        val main = File(root, "composeApp/src/desktopMain/kotlin/com/fileapex/Main.kt").readText()
        val install = main.lines().single { "LogRedaction.install()" in it }
        assertTrue("LogRedaction.install() must be skipped for a CLI invocation: $install", "isCliInvocation" in install)
    }
}
