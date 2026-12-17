package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Linux has no Java trash support, so the system's own `gio trash` does it as the user's file manager would. */
class LinuxGioTrashTest {
    @Test
    fun theCommandNamesTheFileAfterTheOptionEndMarker() {
        var seen: List<String> = emptyList()
        val moved = LinuxGioTrash.trash(File("/home/u/-odd name.txt")) { command -> seen = command; 0 }
        assertTrue(moved)
        assertEquals(listOf("gio", "trash", "--", "/home/u/-odd name.txt"), seen)
    }

    @Test
    fun aFailedOrMissingToolIsNotSuccess() {
        assertFalse(LinuxGioTrash.trash(File("/x")) { 1 })
        assertFalse(LinuxGioTrash.trash(File("/x")) { LinuxGioTrash.TOOL_MISSING })
    }

    @Test
    fun javaIsUsedWhereItCanTrashAndGioOnlyOnLinuxWhereItCannot() {
        assertEquals(TrashRoute.Java, TrashRoute.choose(javaSupportsTrash = true, linux = true))
        assertEquals(TrashRoute.Java, TrashRoute.choose(javaSupportsTrash = true, linux = false))
        assertEquals(TrashRoute.Gio, TrashRoute.choose(javaSupportsTrash = false, linux = true))
        assertEquals(TrashRoute.None, TrashRoute.choose(javaSupportsTrash = false, linux = false))
    }

    @Test
    fun theRealToolMovesAFileOutOfItsFolder() {
        assumeTrue(DesktopPlatformPaths.isLinux() && File("/usr/bin/gio").exists())
        val dir = Files.createTempDirectory(File(System.getProperty("user.home")).toPath(), "fa94-gio").toFile()
        try {
            val file = File(dir, "gone.txt").also { it.writeText("x") }
            assertTrue(LinuxGioTrash.trash(file))
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
