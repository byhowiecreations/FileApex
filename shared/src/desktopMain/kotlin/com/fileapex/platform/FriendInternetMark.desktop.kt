package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.util.logFailureOnce
import com.sun.jna.Library
import com.sun.jna.Native
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.attribute.UserDefinedFileAttributeView

private val WINDOWS_ZONE_IDENTIFIER = "[ZoneTransfer]\r\nZoneId=3\r\n".toByteArray(Charsets.UTF_8)
private const val MAC_QUARANTINE_ATTR = "com.apple.quarantine"

private interface MacXattrLibC : Library {
    fun setxattr(path: String, name: String, value: ByteArray, size: Long, position: Int, options: Int): Int
}

private val macLibC: MacXattrLibC by lazy { Native.load("c", MacXattrLibC::class.java) }

actual fun markReceivedFromInternet(file: File) {
    when {
        DesktopPlatformPaths.isWindows() -> markWindowsZone(file)
        DesktopPlatformPaths.isMacOs() -> markMacQuarantine(file)
    }
}

private fun markWindowsZone(file: File) {
    try {
        val view = Files.getFileAttributeView(file.toPath(), UserDefinedFileAttributeView::class.java) ?: return
        view.write("Zone.Identifier", ByteBuffer.wrap(WINDOWS_ZONE_IDENTIFIER))
    } catch (e: IOException) {
        logFailureOnce("FriendInternetMark: Zone.Identifier", e)
    } catch (e: UnsupportedOperationException) {
        logFailureOnce("FriendInternetMark: Zone.Identifier", e)
    }
}

private fun markMacQuarantine(file: File) {
    val stamp = (System.currentTimeMillis() / 1000L).toString(16)
    val value = "0081;$stamp;FileApex;".toByteArray(Charsets.UTF_8)
    try {
        val rc = macLibC.setxattr(file.absolutePath, MAC_QUARANTINE_ATTR, value, value.size.toLong(), 0, 0)
        if (rc != 0) {
            logFailureOnce("FriendInternetMark: com.apple.quarantine", IOException("setxattr failed errno=${Native.getLastError()}"))
        }
    } catch (e: UnsatisfiedLinkError) {
        logFailureOnce("FriendInternetMark: com.apple.quarantine", IOException(e.message ?: "setxattr unavailable"))
    }
}
