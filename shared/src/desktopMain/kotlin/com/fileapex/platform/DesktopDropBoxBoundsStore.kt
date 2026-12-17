package com.fileapex.platform

import java.awt.Point
import java.awt.Rectangle
import java.util.prefs.Preferences
import kotlin.math.roundToInt

/** The Drop Files box's size rules and where it was last left, in AWT screen coordinates (top-left origin). */
object DesktopDropBoxBoundsStore {
    // The Mac box used to save AppKit coordinates (bottom-left origin) under the old node; they mean nothing to AWT.
    private const val OLD_PREFS_NODE = "com.fileapex.desktop.dropbox"
    private const val PREFS_NODE = "com.fileapex.desktop.dropfiles"
    private const val KEY_SAVED = "saved"
    private const val KEY_X = "x"
    private const val KEY_Y = "y"
    private val OLD_SIZE_KEYS = listOf("width", "height")

    /** The box opens at this size every time: the smallest that shows the whole box with two files. */
    const val DEFAULT_WIDTH_PX = 313
    const val DEFAULT_HEIGHT_PX = 306
    const val MIN_WIDTH_PX = DEFAULT_WIDTH_PX
    const val MIN_HEIGHT_PX = DEFAULT_HEIGHT_PX
    /** One file row (46) and the gap under it (6). */
    const val FILE_ROW_STEP_PX = 52
    private const val ROWS_AT_DEFAULT = 2
    private const val MOST_ROWS_SHOWN = 5

    /** Everything in the box above and below the drop zone: padding, header, gaps and footer. */
    const val BOX_CHROME_PX = 128
    /** The device list's padding, search field and the gap under it. */
    const val PICKER_FIXED_PX = 58
    const val PICKER_ROW_PX = 30
    private const val MOST_DEVICES_SHOWN = 12

    /** Tall enough to list every device up to twelve without scrolling. [titleBarPx] is the window's own title bar. */
    fun heightForPicker(deviceCount: Int, titleBarPx: Int): Int = maxOf(
        DEFAULT_HEIGHT_PX,
        titleBarPx + BOX_CHROME_PX + PICKER_FIXED_PX + deviceCount.coerceIn(0, MOST_DEVICES_SHOWN) * PICKER_ROW_PX
    )

    /** The box height for [fileCount] files, or for the device list when it is open over them, whichever is taller. */
    fun heightFor(fileCount: Int, pickerDevices: Int?, titleBarPx: Int): Int =
        maxOf(heightForFiles(fileCount), pickerDevices?.let { heightForPicker(it, titleBarPx) } ?: 0)

    /** Tall enough to show every file up to five; past that the list scrolls. */
    fun heightForFiles(count: Int): Int =
        DEFAULT_HEIGHT_PX + (count.coerceIn(ROWS_AT_DEFAULT, MOST_ROWS_SHOWN) - ROWS_AT_DEFAULT) * FILE_ROW_STEP_PX

    private val prefs: Preferences by lazy {
        val root = Preferences.userRoot()
        if (root.nodeExists(OLD_PREFS_NODE)) root.node(OLD_PREFS_NODE).removeNode()
        // The size was kept before every open started at the default size; drop it with the old node.
        root.node(PREFS_NODE).apply { OLD_SIZE_KEYS.forEach(::remove) }
    }

    /** The box origin that centres it on the pointer while keeping it whole inside [area]. */
    fun originCenteredOn(pointerX: Int, pointerY: Int, width: Int, height: Int, area: Rectangle): Point {
        val x = (pointerX - width / 2).coerceIn(area.x, maxOf(area.x, area.x + area.width - width))
        val y = (pointerY - height / 2).coerceIn(area.y, maxOf(area.y, area.y + area.height - height))
        return Point(x, y)
    }

    /** An AppKit screen point (bottom-left of the main screen) as an AWT point (top-left). */
    fun awtPointFromCocoa(x: Double, y: Double, primaryScreenHeight: Int): Point =
        Point(x.toInt(), (primaryScreenHeight - y).roundToInt())

    /** Where the box was last left; its size is not kept because every open starts at the default size. */
    fun loadPosition(): Point? {
        if (!prefs.getBoolean(KEY_SAVED, false)) return null
        val x = prefs.getInt(KEY_X, Int.MIN_VALUE)
        val y = prefs.getInt(KEY_Y, Int.MIN_VALUE)
        if (x == Int.MIN_VALUE || y == Int.MIN_VALUE) {
            clear()
            return null
        }
        return Point(x, y)
    }

    fun persistPosition(x: Int, y: Int) {
        prefs.putBoolean(KEY_SAVED, true)
        prefs.putInt(KEY_X, x)
        prefs.putInt(KEY_Y, y)
        prefs.flush()
    }

    fun clear() {
        prefs.remove(KEY_SAVED)
        prefs.remove(KEY_X)
        prefs.remove(KEY_Y)
        prefs.flush()
    }
}
