package com.fileapex.platform

import com.fileapex.i18n.AppI18n
import java.awt.Desktop
import java.io.File

actual fun trashLocalEntries(absolutePaths: List<String>): Boolean {
    if (absolutePaths.isEmpty()) return true
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    val javaSupportsTrash = desktop?.isSupported(Desktop.Action.MOVE_TO_TRASH) == true
    val route = TrashRoute.choose(javaSupportsTrash, DesktopPlatformPaths.isLinux())
    if (route == TrashRoute.None) error(AppI18n.t("trash_failed"))
    for (path in absolutePaths) {
        val file = File(path)
        if (!file.exists()) continue
        val moved = if (route == TrashRoute.Java) desktop?.moveToTrash(file) == true else LinuxGioTrash.trash(file)
        if (!moved) error(AppI18n.t("trash_failed"))
    }
    return true
}

actual fun trashLocalEntriesQuietly(absolutePaths: List<String>) {
    trashLocalEntries(absolutePaths)
}
