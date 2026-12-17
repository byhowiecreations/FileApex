package com.fileapex.platform

import java.awt.Desktop
import java.io.File
import com.fileapex.util.cancellableCatching

actual fun openLocalFile(absolutePath: String, displayName: String) {
    val file = File(absolutePath)
    if (!file.isFile) return
    if (!Desktop.isDesktopSupported()) return
    val desktop = Desktop.getDesktop()
    if (!desktop.isSupported(Desktop.Action.OPEN)) return
    cancellableCatching("OpenLocalFile openLocalFile") { desktop.open(file) }
}


/** Desktops never offer Install ([com.fileapex.update.ApkInstallPolicy]); a package is handed to the system like any file. */
actual fun installLocalPackage(absolutePath: String) {
    openLocalFile(absolutePath)
}

actual fun openLocalFileWith(absolutePath: String) {
    openLocalFile(absolutePath)
}

/** Never offered on desktop ([com.fileapex.ui.explorer.LocalFileActions]); the folder is shown instead so the call is not lost. */
actual fun shareLocalFiles(absolutePaths: List<String>) {
    absolutePaths.firstOrNull()?.let(::showInSystemFileManager)
}

actual fun showInSystemFileManager(absolutePath: String) {
    cancellableCatching("OpenLocalFile showInSystemFileManager") {
        ProcessBuilder(DesktopReveal.command(DesktopPlatformPaths.desktopOs, absolutePath)).start()
    }
}

actual fun systemFileManagerLabelKey(): String = when (DesktopPlatformPaths.desktopOs) {
    DesktopPlatformPaths.DesktopOs.MacOs -> "show_in_finder"
    DesktopPlatformPaths.DesktopOs.Windows -> "show_in_explorer"
    DesktopPlatformPaths.DesktopOs.Linux, DesktopPlatformPaths.DesktopOs.Other -> "show_in_file_manager"
}

/** The system file manager command that shows [path]; Linux has no common "select" flag, so its folder opens. */
object DesktopReveal {
    fun command(os: DesktopPlatformPaths.DesktopOs, path: String): List<String> = when (os) {
        DesktopPlatformPaths.DesktopOs.MacOs -> listOf("open", "-R", path)
        DesktopPlatformPaths.DesktopOs.Windows -> listOf("explorer.exe", "/select,$path")
        DesktopPlatformPaths.DesktopOs.Linux, DesktopPlatformPaths.DesktopOs.Other ->
            listOf("xdg-open", File(path).absoluteFile.parent ?: path)
    }
}
