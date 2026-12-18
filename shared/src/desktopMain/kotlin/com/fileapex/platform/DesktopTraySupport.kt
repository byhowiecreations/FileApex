package com.fileapex.platform

import java.awt.Window

/**
 * Cross-platform desktop tray facade.
 * - macOS: native menu-bar tray ([DesktopMacTrayCoordinator])
 * - Windows: AWT system tray ([DesktopAwtTrayCoordinator])
 * - Linux: StatusNotifier tray through the same coordinator; without a tray host there is no tray and window close exits the app
 */
object DesktopTraySupport {
    val isAvailable: Boolean
        get() = when {
            DesktopPlatformPaths.isMacOs() -> DesktopMacTrayCoordinator.isInstalled()
            DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux() -> DesktopAwtTrayCoordinator.isInstalled()
            else -> false
        }

    fun attachMainWindow(
        window: Window,
        onShowWindow: () -> Unit,
        onHideWindow: () -> Unit,
        onQuit: () -> Unit,
    ) {
        when {
            DesktopPlatformPaths.isMacOs() ->
                DesktopMacTrayCoordinator.attachMainWindow(window, onShowWindow, onHideWindow, onQuit)
            DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux() ->
                DesktopAwtTrayCoordinator.attachMainWindow(window, onShowWindow, onHideWindow, onQuit)
        }
        com.fileapex.friends.installDesktopFriendsNotifications(onShowWindow)
    }

    /** Hides the main window without quitting (menu-bar tray / dock stay alive). */
    fun hideMainWindow() {
        when {
            DesktopPlatformPaths.isMacOs() -> DesktopMacTrayCoordinator.hideMainWindow()
            DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux() -> DesktopAwtTrayCoordinator.hideMainWindow()
        }
    }

    fun showMainWindow() {
        when {
            DesktopPlatformPaths.isMacOs() -> DesktopMacTrayCoordinator.showMainWindow()
            DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux() -> DesktopAwtTrayCoordinator.showMainWindow()
        }
    }

    fun hidesOnClose(trayInstalled: Boolean, closeToTray: Boolean): Boolean = trayInstalled && closeToTray

    /** Returns true when the close request was consumed (hide-to-tray). */
    fun handleCloseRequest(): Boolean = when {
        !hidesOnClose(isAvailable, com.fileapex.di.FileApexServices.settings.desktop.closeToTray.value) -> false
        DesktopPlatformPaths.isMacOs() -> DesktopMacTrayCoordinator.handleCloseRequest()
        DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux() -> DesktopAwtTrayCoordinator.handleCloseRequest()
        else -> false
    }

    /** Removes the tray icon before JVM exit (Windows and Linux). macOS native tray needs no teardown. */
    fun dispose() {
        com.fileapex.friends.disposeDesktopFriendsNotifications()
        if (DesktopPlatformPaths.isWindows() || DesktopPlatformPaths.isLinux()) {
            DesktopAwtTrayCoordinator.dispose()
        }
    }
}
