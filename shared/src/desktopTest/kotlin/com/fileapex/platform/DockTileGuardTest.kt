package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockTileGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.isFile } ?: File("..").resolve(path)

    @Test
    fun theTrayBridgeBuildCompilesTheDockTileSource() {
        assertTrue(repoFile("macos/scripts/build_tray_bridge.sh").readText().contains("\"\$TRAY/MacDockTile.swift\""))
        assertTrue(repoFile("macos/Tray/MacDockTile.swift").isFile)
    }

    @Test
    fun theSwiftExportAndTheKotlinDeclarationShareOneName() {
        assertTrue(repoFile("macos/Tray/MacDockTile.swift").readText().contains("@_cdecl(\"fileapex_tray_set_dock_state\")"))
        assertTrue(
            repoFile("shared/src/desktopMain/kotlin/com/fileapex/platform/DesktopMacTrayNative.kt").readText()
                .contains("fun fileapex_tray_set_dock_state(")
        )
    }

    @Test
    fun theDockTileDrawsOnlyThroughTheDockTileApi() {
        val swift = repoFile("macos/Tray/MacDockTile.swift").readText()
        assertTrue(swift.contains("NSApp.dockTile"))
        assertTrue(swift.contains("badgeLabel"))
    }

    @Test
    fun theDockTileTurnsTheApplicationBadgeOnBeforeSettingTheLabel() {
        val swift = repoFile("macos/Tray/MacDockTile.swift").readText()
        assertTrue(swift.contains("showsApplicationBadge = true"))
        assertTrue(swift.indexOf("showsApplicationBadge = true") < swift.indexOf("badgeLabel ="))
    }

    @Test
    fun theDockTileLeavesNoDebugFileBehind() {
        assertTrue(!repoFile("macos/Tray/MacDockTile.swift").readText().contains("dock-tile-debug"))
    }

    @Test
    fun turningOnTheDockIconAsksMacOsForBadgePermission() {
        val swift = repoFile("macos/Tray/MacDockTile.swift").readText()
        assertTrue(swift.contains("@_cdecl(\"fileapex_tray_request_dock_badge_permission\")"))
        assertTrue(swift.contains("DesktopNotifications.shared.requestPermission()"))
        // macOS asks only once, so the badge, banners and sound have to be in one request.
        val owner = repoFile("macos/Tray/DesktopNotifications.swift").readText()
        assertTrue(owner.contains("UNAuthorizationOptions = [.alert, .sound, .badge]"))
        val requests = repoFile("macos/Tray/MacDockTile.swift").parentFile.listFiles().orEmpty()
            .filter { it.extension == "swift" }.sumOf { Regex("""\.requestAuthorization\(""").findAll(it.readText()).count() }
        assertEquals(1, requests)
        val native = repoFile("shared/src/desktopMain/kotlin/com/fileapex/platform/DesktopMacTrayNative.kt").readText()
        assertTrue(native.contains("fun fileapex_tray_request_dock_badge_permission()"))
        val sync = repoFile("shared/src/desktopMain/kotlin/com/fileapex/platform/DesktopDockTileSync.kt").readText()
        assertTrue(sync.contains("fileapex_tray_request_dock_badge_permission()"))
    }
}
