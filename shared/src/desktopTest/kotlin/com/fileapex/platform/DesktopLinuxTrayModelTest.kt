package com.fileapex.platform

import java.awt.Point
import java.awt.Rectangle
import java.awt.image.BufferedImage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLinuxTrayModelTest {
    @Test
    fun pixmapBytesAreArgbInNetworkOrder() {
        val image = BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, 0x80102030.toInt())
        image.setRGB(1, 0, 0xFFAABBCC.toInt())
        val pixmap = LinuxTrayIcon.pixmapOf(image)
        assertEquals(2, pixmap.width)
        assertEquals(1, pixmap.height)
        assertArrayEquals(
            byteArrayOf(0x80.toByte(), 0x10, 0x20, 0x30, 0xFF.toByte(), 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte()),
            pixmap.argb
        )
    }

    @Test
    fun pixmapOfAnyImageTypeIsConvertedToArgb() {
        val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, 0x112233)
        val pixmap = LinuxTrayIcon.pixmapOf(image)
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0x11, 0x22, 0x33), pixmap.argb)
    }

    @Test
    fun anAnchorOfZeroZeroMeansTheShellGaveNoPosition() {
        val workArea = Rectangle(0, 32, 1920, 1048)
        assertEquals(Point(1920, 32), LinuxTrayAnchor.resolve(0, 0, workArea, pointer = null))
    }

    @Test
    fun aPositionFromTheHostIsUsedAsGiven() {
        val workArea = Rectangle(0, 0, 1920, 1080)
        assertEquals(Point(1800, 1050), LinuxTrayAnchor.resolve(1800, 1050, workArea, pointer = Point(5, 5)))
    }

    @Test
    fun withoutAHostPositionTheKnownPointerIsUsed() {
        val workArea = Rectangle(0, 0, 1920, 1080)
        assertEquals(Point(1700, 12), LinuxTrayAnchor.resolve(0, 0, workArea, pointer = Point(1700, 12)))
    }

    @Test
    fun theItemDescribesItselfAsAnApplicationStatusIconWithoutAMenu() {
        val item = LinuxStatusNotifierProperties(title = "FileApex", icon = LinuxTrayIcon.pixmapOf(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)))
        assertEquals("ApplicationStatus", item.category)
        assertEquals("Active", item.status)
        assertEquals("fileapex", item.id)
        assertEquals("/NO_MENU", item.menuPath)
        assertTrue(item.itemIsMenu.not())
    }

    @Test
    fun theWatcherNameIsTheKdeOneUsedByEveryHost() {
        assertEquals("org.kde.StatusNotifierWatcher", LinuxStatusNotifier.WATCHER_NAME)
        assertEquals("/StatusNotifierWatcher", LinuxStatusNotifier.WATCHER_PATH)
        assertEquals("/StatusNotifierItem", LinuxStatusNotifier.ITEM_PATH)
    }

    @Test
    fun hideToTrayOnlyWhenAHostIsRegistered() {
        assertFalse(LinuxStatusNotifier.shouldHideOnClose(hostRegistered = false))
        assertTrue(LinuxStatusNotifier.shouldHideOnClose(hostRegistered = true))
    }
}
