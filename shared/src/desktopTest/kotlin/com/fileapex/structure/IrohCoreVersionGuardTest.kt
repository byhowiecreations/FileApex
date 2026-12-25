package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The relay and the browser client of a shared link are built from the same Iroh core as the app's library (iroh-ffi 2.0.0). */
class IrohCoreVersionGuardTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val core = "1.7.0"

    private fun locked(crateFolder: String): Map<String, String> =
        Regex("""name = "([^"]+)"\nversion = "([^"]+)"""").findAll(File(root, "native/$crateFolder/Cargo.lock").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

    @Test
    fun theRelayIsOnTheAppsCore() {
        val versions = locked("droprelay")
        for (crate in listOf("iroh-relay", "iroh-base", "iroh-dns", "noq-proto")) assertEquals(crate, core, versions[crate])
    }

    @Test
    fun theBrowserClientIsOnTheAppsCoreAndPrefersThePostQuantumExchange() {
        val versions = locked("dropweb")
        for (crate in listOf("iroh", "iroh-relay", "noq-proto")) assertEquals(crate, core, versions[crate])
        assertTrue(File(root, "native/dropweb/Cargo.toml").readText().contains("tls-ring-ml-kem"))
    }
}
