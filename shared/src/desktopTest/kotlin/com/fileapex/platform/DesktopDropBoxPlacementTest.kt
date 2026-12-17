package com.fileapex.platform

import java.awt.Point
import java.awt.Rectangle
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopDropBoxPlacementTest {
    private val screen = Rectangle(0, 25, 1440, 875)

    @Test
    fun theBoxCentresOnThePointer() {
        assertEquals(Point(600, 350), DesktopDropBoxBoundsStore.originCenteredOn(720, 500, 240, 300, screen))
    }

    @Test
    fun nearAnEdgeTheBoxStaysWholeOnTheScreenBelowTheMenuBar() {
        assertEquals(Point(0, 25), DesktopDropBoxBoundsStore.originCenteredOn(10, 30, 240, 300, screen))
        assertEquals(Point(1200, 600), DesktopDropBoxBoundsStore.originCenteredOn(1439, 899, 240, 300, screen))
    }

    @Test
    fun aMacPointerFromTheBottomOfTheMainScreenTurnsIntoAScreenPointFromTheTop() {
        assertEquals(Point(811, 56), DesktopDropBoxBoundsStore.awtPointFromCocoa(811.4, 1044.0, primaryScreenHeight = 1100))
    }

    @Test
    fun theBoxOpensAtTheSizeThatShowsTwoFilesAndGrowsARowPerFileUpToFive() {
        val base = DesktopDropBoxBoundsStore.DEFAULT_HEIGHT_PX
        assertEquals(base, DesktopDropBoxBoundsStore.heightForFiles(0))
        assertEquals(base, DesktopDropBoxBoundsStore.heightForFiles(2))
        assertEquals(base + DesktopDropBoxBoundsStore.FILE_ROW_STEP_PX, DesktopDropBoxBoundsStore.heightForFiles(3))
        assertEquals(base + 3 * DesktopDropBoxBoundsStore.FILE_ROW_STEP_PX, DesktopDropBoxBoundsStore.heightForFiles(5))
        assertEquals("then it scrolls", DesktopDropBoxBoundsStore.heightForFiles(5), DesktopDropBoxBoundsStore.heightForFiles(40))
        assertEquals(DesktopDropBoxBoundsStore.MIN_HEIGHT_PX, DesktopDropBoxBoundsStore.DEFAULT_HEIGHT_PX)
        assertEquals(DesktopDropBoxBoundsStore.MIN_WIDTH_PX, DesktopDropBoxBoundsStore.DEFAULT_WIDTH_PX)
    }

    @Test
    fun theDeviceListGrowsTheBoxToShowEveryDeviceUpToTwelve() {
        val titleBar = 28
        val store = DesktopDropBoxBoundsStore
        assertEquals("a few devices fit the default box", store.DEFAULT_HEIGHT_PX, store.heightForPicker(1, titleBar))
        val ten = store.heightForPicker(10, titleBar)
        assertEquals(titleBar + store.BOX_CHROME_PX + store.PICKER_FIXED_PX + 10 * store.PICKER_ROW_PX, ten)
        assertEquals(ten + store.PICKER_ROW_PX, store.heightForPicker(11, titleBar))
        assertEquals("then the list scrolls", store.heightForPicker(12, titleBar), store.heightForPicker(40, titleBar))
        assertEquals("a taller title bar adds its own height", ten + 4, store.heightForPicker(10, titleBar + 4))
    }

    @Test
    fun theBoxIsTallEnoughForWhicheverOfFilesOrDevicesNeedsMore() {
        val store = DesktopDropBoxBoundsStore
        assertEquals(store.heightForFiles(5), store.heightFor(fileCount = 5, pickerDevices = null, titleBarPx = 28))
        assertEquals(store.heightForPicker(10, 28), store.heightFor(fileCount = 3, pickerDevices = 10, titleBarPx = 28))
        assertEquals(store.heightForFiles(5), store.heightFor(fileCount = 5, pickerDevices = 2, titleBarPx = 28))
    }
}
