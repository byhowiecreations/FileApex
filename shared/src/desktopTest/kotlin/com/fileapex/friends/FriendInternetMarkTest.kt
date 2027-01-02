package com.fileapex.friends

import com.fileapex.friends.transfer.FriendReceiveFiles
import com.fileapex.network.SocketFileStreamer
import com.fileapex.platform.DesktopPlatformPaths
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.attribute.UserDefinedFileAttributeView
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FriendInternetMarkTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("friend-mark-test").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun friendPublishMarksFileFromInternetAndSurvivesAtomicRename() {
        val part = File(dir, ".fileapex-00112233445566778899aabbccddeeff.part")
        part.writeText("hello from a friend")
        val published = FriendReceiveFiles.publish(part, "greeting.txt")
        assertTrue(published.isFile)

        when {
            DesktopPlatformPaths.isMacOs() -> {
                val quarantine = readMacQuarantine(published)
                assertTrue("Expected com.apple.quarantine on macOS, got: $quarantine", quarantine != null && quarantine.startsWith("0081;") && ";FileApex;" in quarantine)
            }
            DesktopPlatformPaths.isWindows() -> {
                val zone = readWindowsZoneIdentifier(published)
                assertTrue("Expected Zone.Identifier on Windows, got: $zone", zone != null && "ZoneId=3" in zone)
            }
        }
    }

    @Test
    fun pairedDeviceTransferDoesNotMarkFileFromInternet() {
        val part = File(dir, "paired.txt.fileapex-part")
        part.writeText("hello from my own device")
        val target = File(dir, "paired.txt")
        val finalized = File(SocketFileStreamer.finalizePart(part.absolutePath, target.absolutePath))
        assertTrue(finalized.isFile)

        when {
            DesktopPlatformPaths.isMacOs() -> {
                val quarantine = readMacQuarantine(finalized)
                assertFalse("Paired file must not have com.apple.quarantine, got: $quarantine", quarantine != null)
            }
            DesktopPlatformPaths.isWindows() -> {
                val zone = readWindowsZoneIdentifier(finalized)
                assertFalse("Paired file must not have Zone.Identifier, got: $zone", zone != null)
            }
        }
    }

    private fun readMacQuarantine(file: File): String? {
        val process = ProcessBuilder("/usr/bin/xattr", "-p", "com.apple.quarantine", file.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        return if (process.waitFor() == 0 && output.isNotEmpty()) output else null
    }

    private fun readWindowsZoneIdentifier(file: File): String? {
        val view = Files.getFileAttributeView(file.toPath(), UserDefinedFileAttributeView::class.java) ?: return null
        if ("Zone.Identifier" !in view.list()) return null
        val buf = ByteBuffer.allocate(view.size("Zone.Identifier"))
        view.read("Zone.Identifier", buf)
        return String(buf.array(), Charsets.UTF_8)
    }
}
