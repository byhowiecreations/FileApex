package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Computers and Docker nodes accept only post-quantum TLS from Android, and Android's own TLS has none. Every Android
 * build therefore needs the bundled Conscrypt, the one F-Droid builds from the stripped source tree as well.
 */
class AndroidTlsProviderGuardTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    /** The file as the F-Droid recipe leaves it. */
    private fun asBuiltByFdroid(path: String) = File(root, path).readLines().filterNot { "fdroid:remove" in it }

    @Test
    fun everyAndroidBuildInstallsTheSameTlsProvider() {
        val owners = File(root, "shared/src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && Regex("""(?m)^object AndroidTlsProvider\b""").containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toList()
        assertEquals(listOf("shared/src/androidMain/kotlin/com/fileapex/platform/AndroidTlsProvider.kt"), owners)
        assertTrue(File(root, owners.single()).readText().contains("TlsContexts.provider = Conscrypt.newProvider()"))
    }

    @Test
    fun theFdroidSourceTreeKeepsConscrypt() {
        assertTrue(asBuiltByFdroid("gradle/libs.versions.toml").any { it.startsWith("conscrypt-android = ") })
        val build = asBuiltByFdroid("shared/build.gradle.kts")
        val dependency = build.indexOfFirst { "implementation(libs.conscrypt.android)" in it }
        assertTrue("conscrypt is not a dependency of the F-Droid build", dependency >= 0)
        val indent = build[dependency].takeWhile { it == ' ' }.length
        val enclosing = build.subList(0, dependency).last { it.isNotBlank() && it.takeWhile { c -> c == ' ' }.length < indent }
        assertTrue("conscrypt must not depend on the flavor: $enclosing", "fileapexFdroid" !in enclosing)
    }
}
