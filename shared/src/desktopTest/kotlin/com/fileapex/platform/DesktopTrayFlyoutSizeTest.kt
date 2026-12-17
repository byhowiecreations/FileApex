package com.fileapex.platform

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.fileapex.data.settings.TrayMenuStyle
import java.awt.Dimension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tray window is sized from the menu as it was last drawn, never from a guess made before the menu redrew: the
 * Simple menu opened after Full was shown kept Full's height on Windows.
 */
class DesktopTrayFlyoutSizeTest {
    private val density = 1.5f

    private fun devices(count: Int) = List(count) { i -> DesktopTrayDeviceSnapshot("d$i", "Device ${i + 1}", true, iconKind = "WindowsPc") }

    /** The size the menu reports when drawn in a window of [windowHeightPx]. */
    private fun reportedSize(style: TrayMenuStyle, deviceCount: Int, windowHeightPx: Int, pick: TrayPick? = null): IntSize {
        var reported = IntSize.Zero
        val scene = ImageComposeScene(width = (trayMenuWidthDp(1) * density).toInt(), height = windowHeightPx, density = Density(density)) {
            DesktopWindowsTrayMenu(
                devices = devices(deviceCount),
                selectedDeviceIds = emptySet(),
                columns = 1,
                checkingBatteries = false,
                style = style,
                pick = pick,
                onPick = {},
                onOpenDropFiles = {},
                onDeviceClick = {},
                onDeviceCtrlClick = {},
                onSendClipboard = {},
                onBrowse = {},
                onPostNote = {},
                onCheckBatteries = {},
                onSendMulti = {},
                onLaunchApp = {},
                onQuitApp = {},
                modifier = Modifier.reportsTrayContentSize { reported = it }
            )
        }
        scene.render()
        scene.close()
        return reported
    }

    @Test
    fun theSimpleMenuInATallWindowReportsOnlyItsOwnHeight() {
        val full = reportedSize(TrayMenuStyle.Full, 12, windowHeightPx = 2000)
        val simple = reportedSize(TrayMenuStyle.Simple, 12, windowHeightPx = 2000)
        assertTrue("Full with 12 devices is tall: $full", full.height > 600 * density)
        assertTrue("Simple is only its buttons: $simple", simple.height < 200 * density)
        assertEquals(full.width, simple.width)
    }

    @Test
    fun aMenuTallerThanItsWindowReportsItsWholeHeightSoTheWindowCanGrow() {
        val inTallWindow = reportedSize(TrayMenuStyle.Simple, 6, windowHeightPx = 2000, pick = TrayPick.Browse)
        val inShortWindow = reportedSize(TrayMenuStyle.Simple, 6, windowHeightPx = 150, pick = TrayPick.Browse)
        assertTrue(inTallWindow.height > 150)
        assertEquals(inTallWindow, inShortWindow)
    }

    @Test
    fun theWindowSizeIsTheDrawnSizeInScreenUnitsRoundedUp() {
        assertEquals(Dimension(216, 101), trayWindowSize(IntSize(324, 151), 1.5f))
        assertEquals(Dimension(300, 200), trayWindowSize(IntSize(300, 200), 1f))
    }
}
