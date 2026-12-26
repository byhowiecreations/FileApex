package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.awt.Desktop
import java.io.File
import java.net.URI

/** Opens a web page or a file with the system's own app. Java can do neither on Linux without the GNOME libraries (KDE, for one), so there xdg-open takes over. */
object DesktopOpen {
    fun page(url: String): Boolean = openWith(url, viaJava = { viaJava(Desktop.Action.BROWSE) { it.browse(URI(url)) } })

    fun file(file: File): Boolean = openWith(file.absolutePath, viaJava = { viaJava(Desktop.Action.OPEN) { it.open(file) } })

    internal fun openWith(
        target: String,
        os: DesktopPlatformPaths.DesktopOs = DesktopPlatformPaths.desktopOs,
        viaJava: () -> Boolean,
        start: (List<String>) -> Boolean = ::startDetached
    ): Boolean = viaJava() || (os == DesktopPlatformPaths.DesktopOs.Linux && start(listOf("xdg-open", target)))

    private fun viaJava(action: Desktop.Action, open: (Desktop) -> Unit): Boolean =
        cancellableCatching("DesktopOpen ${action.name}") {
            if (!DesktopDisplayEnv.awtUsable() || !Desktop.isDesktopSupported()) return@cancellableCatching false
            val desktop = Desktop.getDesktop()
            if (!desktop.isSupported(action)) return@cancellableCatching false
            open(desktop)
            true
        }.getOrDefault(false)

    private fun startDetached(command: List<String>): Boolean = cancellableCatching("DesktopOpen xdg-open") {
        ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }.isSuccess
}
