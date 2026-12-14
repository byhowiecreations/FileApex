package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NativeHostRegistrationTest {
    private lateinit var home: File

    @Before fun setUp() { home = Files.createTempDirectory("native-host").toFile() }
    @After fun tearDown() { home.deleteRecursively() }

    @Test
    fun theManifestNamesTheHelperAndAllowsOnlyTheFileApexExtension() {
        val obj = Json.parseToJsonElement(NativeHostRegistration.manifest("/opt/FileApex/fileapex-host")).jsonObject
        assertEquals("com.fileapex.host", obj["name"]!!.jsonPrimitive.content)
        assertEquals("/opt/FileApex/fileapex-host", obj["path"]!!.jsonPrimitive.content)
        assertEquals("stdio", obj["type"]!!.jsonPrimitive.content)
        assertEquals(listOf("fileapex@local.fileapex"), obj["allowed_extensions"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse(obj.containsKey("allowed_origins"))
    }

    @Test
    fun theManifestFolderIsPerUserOnEachSystem() {
        assertEquals(File(home, "Library/Application Support/Mozilla/NativeMessagingHosts"), NativeHostRegistration.manifestDirectory(DesktopPlatformPaths.DesktopOs.MacOs, home))
        assertEquals(File(home, ".mozilla/native-messaging-hosts"), NativeHostRegistration.manifestDirectory(DesktopPlatformPaths.DesktopOs.Linux, home))
    }

    @Test
    fun theRegistryKeyIsUnderTheCurrentUserHive() {
        assertEquals("HKCU\\Software\\Mozilla\\NativeMessagingHosts\\com.fileapex.host", NativeHostRegistration.registryKey())
    }

    @Test
    fun registeringWritesTheManifestAndUnregisteringRemovesIt() {
        val dir = File(home, "hosts")
        val file = NativeHostRegistration.writeManifest(dir, "/opt/FileApex/fileapex-host")
        assertEquals("com.fileapex.host.json", file.name)
        assertTrue(file.readText().contains("/opt/FileApex/fileapex-host"))
        NativeHostRegistration.removeManifest(dir)
        assertFalse(file.exists())
    }

    @Test
    fun registeringTwiceKeepsOneCurrentFile() {
        val dir = File(home, "hosts")
        NativeHostRegistration.writeManifest(dir, "/old/fileapex-host")
        NativeHostRegistration.writeManifest(dir, "/new/fileapex-host")
        assertEquals(listOf("com.fileapex.host.json"), dir.list()!!.toList())
        assertTrue(File(dir, "com.fileapex.host.json").readText().contains("/new/"))
    }

    @Test
    fun theHelperNextToTheAppIsFoundPerSystem() {
        assertEquals(File("/Applications/FileApex.app/Contents/MacOS/fileapex-host"), NativeHostRegistration.helperPath(DesktopPlatformPaths.DesktopOs.MacOs, File("/Applications/FileApex.app/Contents/MacOS")))
        assertEquals(File("C:/Program Files/FileApex/fileapex-host.exe"), NativeHostRegistration.helperPath(DesktopPlatformPaths.DesktopOs.Windows, File("C:/Program Files/FileApex")))
        assertEquals(File("/opt/fileapex/bin/fileapex-host"), NativeHostRegistration.helperPath(DesktopPlatformPaths.DesktopOs.Linux, File("/opt/fileapex/bin")))
    }

    @Test
    fun windowsPointsTheRegistryDefaultValueAtTheManifestFile() {
        val manifest = File(home, "com.fileapex.host.json")
        assertEquals(
            listOf("reg", "add", "HKCU\\Software\\Mozilla\\NativeMessagingHosts\\com.fileapex.host", "/ve", "/t", "REG_SZ", "/d", manifest.absolutePath, "/f"),
            NativeHostRegistration.registryCommand(manifest)
        )
    }

    @Test
    fun aMissingHelperRegistersNothing() {
        val dir = File(home, "hosts")
        assertFalse(NativeHostRegistration.registerIfPresent(DesktopPlatformPaths.DesktopOs.Linux, home, File(home, "no-such-helper")))
        assertFalse(dir.exists())
        assertFalse(File(home, ".mozilla/native-messaging-hosts").exists())
    }

    @Test
    fun anExistingHelperIsRegisteredWithItsAbsolutePath() {
        val helper = File(home, "fileapex-host").also { it.writeText("x") }
        assertTrue(NativeHostRegistration.registerIfPresent(DesktopPlatformPaths.DesktopOs.Linux, home, helper))
        val manifest = File(home, ".mozilla/native-messaging-hosts/com.fileapex.host.json")
        assertTrue(manifest.readText().contains(helper.absolutePath.replace("\\", "\\\\")))
    }
}
