package com.fileapex.platform

import java.awt.Point
import java.awt.Rectangle
import java.awt.image.BufferedImage

internal class LinuxTrayPixmap(val width: Int, val height: Int, val argb: ByteArray)

internal object LinuxTrayIcon {
    /** The StatusNotifierItem IconPixmap format: ARGB32, one byte per channel, network byte order. */
    fun pixmapOf(image: BufferedImage): LinuxTrayPixmap {
        val width = image.width
        val height = image.height
        val bytes = ByteArray(width * height * 4)
        var offset = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val argb = image.getRGB(x, y)
                bytes[offset++] = (argb ushr 24).toByte()
                bytes[offset++] = (argb ushr 16).toByte()
                bytes[offset++] = (argb ushr 8).toByte()
                bytes[offset++] = argb.toByte()
            }
        }
        return LinuxTrayPixmap(width, height, bytes)
    }
}

internal object LinuxTrayAnchor {
    /**
     * GNOME's AppIndicator host reports 0,0 and Wayland hides the pointer outside our windows, so with no position from
     * the host the last known pointer is used, else the top right corner of the work area where the panel icons sit.
     */
    fun resolve(x: Int, y: Int, workArea: Rectangle, pointer: Point?): Point = when {
        x != 0 || y != 0 -> Point(x, y)
        pointer != null -> Point(pointer)
        else -> Point(workArea.x + workArea.width, workArea.y)
    }
}

internal class LinuxStatusNotifierProperties(val title: String, val icon: LinuxTrayPixmap) {
    val id: String = "fileapex"
    val category: String = "ApplicationStatus"
    val status: String = "Active"
    val menuPath: String = "/NO_MENU"
    val itemIsMenu: Boolean = false
}

internal object LinuxStatusNotifier {
    const val WATCHER_NAME = "org.kde.StatusNotifierWatcher"
    const val WATCHER_PATH = "/StatusNotifierWatcher"
    const val ITEM_PATH = "/StatusNotifierItem"

    /** Hiding the window to a tray nobody shows would strand the app, so closing only hides when a host is registered. */
    fun shouldHideOnClose(hostRegistered: Boolean): Boolean = hostRegistered
}
