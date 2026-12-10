package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Silicon and Intel builds must bundle the same Java, and the Go toolchain must match go.mod. The JDK version is written
 * once, in toolchain.properties; everything that needs it reads that file, so no other file may spell a JDK version.
 */
class JdkVersionGuardTest {
    private val readers = listOf("gradlew", "gradlew.bat", "composeApp/build.gradle.kts")
    private val literal = Regex("""jdk-21\.0\.\d+(\.\d+)?\+\d+""")
    private fun text(name: String) = File("../$name").readText()

    private val jdk = Regex("""(?m)^jdk=(\S+)$""").find(text("toolchain.properties"))?.groupValues?.get(1)

    @Test fun theJdkVersionIsWrittenOnceInToolchainProperties() {
        assertTrue("toolchain.properties needs jdk=21.<minor>.<patch>[.<hotfix>]+<build>", jdk != null && Regex("""21\.0\.\d+(\.\d+)?\+\d+""").matches(jdk))
        (readers + "gradle.properties" + "scripts/build-fileapex.sh").forEach {
            assertFalse("$it spells a JDK version; read toolchain.properties instead", literal.containsMatchIn(text(it)))
        }
    }

    @Test fun everyReaderOfTheJdkVersionReadsToolchainProperties() {
        (readers + "scripts/build-fileapex.sh").forEach {
            assertTrue("$it must read toolchain.properties", text(it).contains("toolchain.properties"))
        }
    }

    @Test fun theBuildJdkIsTheCurrentTemurinPatch() {
        assertEquals("21.0.13.1+2", jdk)
    }

    @Test fun theRuntimeJdkIsOneLineInToolchainPropertiesAndHasTheHybridTlsGroup() {
        val runtime = Regex("""(?m)^runtimejdk=(\S+)$""").find(text("toolchain.properties"))?.groupValues?.get(1)
        assertTrue("runtimejdk must be a JDK 27 or newer Temurin version", runtime != null && Regex("""(2[7-9]|[3-9]\d)\.\d+(\.\d+)*\+\d+""").matches(runtime))
        val runtimeLiteral = Regex("""jdk-(2[7-9]|[3-9]\d)\.\d+""")
        (readers + "shared/build.gradle.kts" + "gradle/runtime-jdk.gradle.kts" + "scripts/build-fileapex.sh" + "scripts/build_linux.sh").forEach {
            assertFalse("$it spells the runtime JDK version; read toolchain.properties instead", runtimeLiteral.containsMatchIn(text(it)))
        }
        listOf("composeApp/build.gradle.kts", "shared/build.gradle.kts").forEach {
            assertTrue("$it must take the runtime JDK from gradle/runtime-jdk.gradle.kts", text(it).contains("gradle/runtime-jdk.gradle.kts"))
        }
        assertTrue(text("gradle/runtime-jdk.gradle.kts").contains("toolchain.properties"))
    }

    @Test fun theIntelMacBundlesAnX64CopyOfTheRuntimeJdkNotItsBuildJdk() {
        val resolver = text("gradle/runtime-jdk.gradle.kts")
        assertFalse("the Intel runtime must not be the JAVA_HOME build JDK", resolver.contains("add(File(System.getenv(\"JAVA_HOME\")!!))"))
        assertTrue("the Intel runtime lives in ~/.jdks/jdk-<runtimejdk>-x64", resolver.contains("jdk-\$version\${if (intelBuild) \"-x64\" else \"\"}/Contents/Home"))
        assertFalse("the Intel app is no longer classical only", resolver.contains("classical key exchange only"))
        assertTrue(
            "the jlink rebuild for x86_64 must use the runtime JDK, not the build JDK",
            text("composeApp/build.gradle.kts").contains("\"x86_64\" -> File(System.getProperty(\"user.home\"), \".jdks/jdk-\$runtimeJdkVersion-x64/Contents/Home\")")
        )
        val script = text("scripts/build-fileapex.sh")
        assertTrue("the doctor must check the Intel runtime JDK", script.contains("Runtime JDK (Intel)"))
        assertTrue(script.contains("jdk-\$runtime_version-x64"))
    }

    @Test fun theGoToolchainDefaultsAgreeWithGoMod() {
        val goMod = Regex("""(?m)^go (\S+)$""").find(text("native/tsnet/go.mod"))!!.groupValues[1]
        listOf("macos/scripts/build_tsnet.sh", "windows/scripts/build_tsnet.bat").forEach {
            val pins = Regex("""go\d+\.\d+\.\d+""").findAll(text(it).lines().filter { l -> l.contains("GOTOOLCHAIN=") }.joinToString("\n")).map { m -> m.value }.toSet()
            assertEquals("$it pins one Go toolchain", setOf("go$goMod"), pins)
        }
    }
}
