package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A desktop package carries the native libraries of its own platform and architecture and nothing else: the SQLite, Iroh,
 * JNA, JLine and Skia natives come from slim jars built for the build host (`composeApp/desktop-slim-jars.gradle.kts`).
 * No native binary may sit in the shared module's resources, where it would travel into every package.
 */
class DesktopNativesGuardTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val slimScript = File(root, "composeApp/desktop-slim-jars.gradle.kts").readText()
    private val composeBuild = File(root, "composeApp/build.gradle.kts").readText()

    @Test
    fun noNativeBinaryLivesInTheSharedModuleResources() {
        val natives = root.resolve("shared/src").walkTopDown()
            .filter { it.isFile && it.extension in setOf("dylib", "so", "dll", "jnilib") }
            .map { it.relativeTo(root).path }.toList()
        assertTrue("native binaries in shared resources would ship in every package: $natives", natives.isEmpty())
        assertFalse(File(root, "shared/src/desktopMain/resources/natives").exists())
    }

    @Test
    fun everySlimNativeJarIsDefinedPutOnTheRuntimeClasspathAndLeftOutOfTheFullOne() {
        val slimTasks = listOf("slimSqliteJar", "slimIrohJar", "slimJnaJar", "slimJlineJar", "slimJlineNativeJar", "slimSkikoRuntimeJar")
        for (task in slimTasks) {
            assertTrue("$task is not registered", slimScript.contains("""register<Jar>("$task")"""))
            assertTrue("$task is not on the desktop runtime classpath", composeBuild.contains("""tasks.named("$task")"""))
        }
        val excluded = listOf(
            """group = "androidx.sqlite", module = "sqlite-bundled-jvm"""",
            """group = "computer.iroh", module = "iroh"""",
            """group = "net.java.dev.jna", module = "jna"""",
            """group = "org.jline", module = "jline"""",
            """group = "org.jline", module = "jline-native"""",
            """group = "org.jetbrains.skiko"""",
        )
        for (rule in excluded) assertTrue("the full jar is not excluded: $rule", slimScript.contains(rule))
    }

    @Test
    fun everySlimNativeJarChecksItKeepsTheNativeOfTheBuildHost() {
        assertTrue(slimScript.contains("The JNA jar has no native for this machine"))
        assertTrue(slimScript.contains("The JLine jars have no native for this machine"))
        assertTrue(slimScript.contains("The Skia runtime jar has no library for this machine"))
    }

    @Test
    fun irohIsThePublishedReleaseOnEveryPlatform() {
        val settings = File(root, "settings.gradle.kts").readText()
        val sharedBuild = File(root, "shared/build.gradle.kts").readText()
        assertTrue("desktop must use the catalog version", sharedBuild.contains("implementation(libs.iroh)"))
        assertTrue("Android must use the catalog version", sharedBuild.contains("implementation(libs.iroh.android)"))
        assertTrue("the slim jar must start from the catalog version", slimScript.contains("""catalog.findLibrary("iroh")"""))
        for ((name, text) in listOf("settings" to settings, "shared" to sharedBuild, "slim jars" to slimScript)) {
            assertFalse("$name names a rebuilt Iroh copy", Regex("""computer\.iroh:iroh(-android)?:|\.fileapex/maven|fileapex\.iroh|fileapex\.noiroh""").containsMatchIn(text))
        }
        assertFalse("no build may leave Iroh out except F-Droid", File(root, "shared/src/irohStub").exists())
    }

    /** What a task leaves out is not an input Gradle sees, so the Intel DMG got the M-series libraries the build before it had made. */
    @Test fun everyJarCutToOneChipNamesThatChipAsAnInput() {
        val expected = mapOf(
            "val slimIroh = " to "irohNatives", "val slimSqlite = " to "sqliteNatives", "val slimJna = " to "jnaPlatform",
            "fun configureSlimJline(" to "jlineHost", "val slimSkikoRuntime = " to "skikoRuntimeSuffix"
        )
        for ((start, value) in expected) {
            val body = slimScript.substringAfter(start, "").substringBefore("\n}\n")
            assertTrue("$start must declare $value", Regex("""inputs\.property\("natives", $value(\.toString\(\))?\)""").containsMatchIn(body))
        }
    }
}
