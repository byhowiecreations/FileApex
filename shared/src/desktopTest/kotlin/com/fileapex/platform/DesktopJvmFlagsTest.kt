package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesktopJvmFlagsTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    private fun launcherOptions(): List<String> {
        val gradle = File(root, "composeApp/build.gradle.kts").readText()
        val block = gradle.substringAfter("jvmArgs += listOf(").substringBefore("\n        )")
        return Regex("\"(-[^\"]+)\"").findAll(block).map { it.groupValues[1] }.toList()
    }

    private fun launcherFlags(): List<String> = launcherOptions().filter { it.startsWith("-X") }

    private fun java(vararg arguments: String): String {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(listOf(java) + arguments).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        assertEquals("the JVM must accept the launcher options:\n$text", 0, process.waitFor())
        return text
    }

    private fun finalFlags(flags: List<String>): Map<String, String> =
        java(*flags.toTypedArray(), "-XX:+PrintFlagsFinal", "-version").lines()
            .mapNotNull { Regex("""^\s*\S+\s+(\w+)\s+=\s+(\S+)""").find(it) }.associate { it.groupValues[1] to it.groupValues[2] }

    /** An option can be dropped by a newer Java with only a warning, so a check on the build JDK says nothing about the app. */
    @Test
    fun theseTestsRunOnTheJavaTheAppShipsWith() {
        val shipped = Regex("(?m)^runtimejdk=(\\d+)").find(File(root, "toolchain.properties").readText())!!.groupValues[1]
        assertEquals(shipped, Runtime.version().feature().toString())
    }

    @Test
    fun theShippedJavaTakesEveryLauncherOptionWithoutAWarning() {
        val text = java(*launcherOptions().toTypedArray(), "-version")
        assertFalse(text, text.contains("warning", ignoreCase = true))
    }

    /** JNA loads native code from the class path; without the permission Java prints four lines at every start. */
    @Test
    fun nativeLibrariesLoadWithoutAWarning() {
        val jna = File(com.sun.jna.Native::class.java.protectionDomain.codeSource.location.toURI()).path
        val text = java(*launcherOptions().toTypedArray(), "-cp", jna, "com.sun.jna.Native")
        assertFalse(text, text.contains("warning", ignoreCase = true))
    }

    /** 1 GB is what a 4 GB computer had with the old share of memory; a folder of 300 000 files needs about 100 MB. */
    @Test
    fun theDesktopLauncherCapsTheHeapAndTrimsTheCollectorThreads() {
        val values = finalFlags(launcherFlags())
        assertEquals("2", values["ParallelGCThreads"])
        assertEquals("1", values["ConcGCThreads"])
        assertEquals(1024L, values.getValue("MaxHeapSize").toLong() / 1048576)
        assertTrue("initial heap ${values.getValue("InitialHeapSize").toLong() / 1048576} MB", values.getValue("InitialHeapSize").toLong() <= 128L * 1048576)
    }

    @Test
    fun theCollectorStaysG1SoALargeFolderDoesNotStallTheInterface() {
        assertTrue(launcherFlags().none { it.contains("UseSerialGC") || it.contains("UseParallelGC") || it.contains("UseZGC") })
    }
}
