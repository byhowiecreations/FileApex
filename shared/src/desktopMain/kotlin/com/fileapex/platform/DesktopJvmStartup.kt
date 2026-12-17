package com.fileapex.platform

import com.fileapex.util.cancellableCatching

/**
 * Cross-platform desktop JVM entry hooks. Mac-only registrars and native bridges
 * are invoked only when [DesktopPlatformPaths.isMacOs].
 */
object DesktopJvmStartup {
    /** The window class on Linux; every package launcher names it in StartupWMClass (`composeApp/linux/FileApex.desktop`). */
    const val LINUX_WINDOW_CLASS = "FileApex"

    /** [args] are the launch arguments the graphics watcher passes on if it has to start the app again. */
    fun onMainEntry(atSignIn: Boolean = false, args: List<String> = emptyList()) {
        DesktopLifecycleLog.markProcessStart()
        DesktopCrashHandler.install()
        sanitizeTempDirectories()
        configureWindowsSkikoRendering(atSignIn, args)
        if (DesktopPlatformPaths.isMacOs()) {
            DesktopMacTrayBridge.preload()
        }
        prepareWindow()
    }

    /** The background service starts no window toolkit; [prepareWindow] runs when a window is first asked for. */
    fun onHeadlessEntry() {
        DesktopLifecycleLog.markProcessStart()
    }

    /** Toolkit settings that must be in place before the first window of the process exists. */
    fun prepareWindow() {
        pinLinuxSwingLookAndFeel(DesktopPlatformPaths.isLinux(), System::getProperty) { key, value -> System.setProperty(key, value) }
        configureLinuxWindowClass()
        DesktopUriHandler.installOpenUriHandler()
    }

    /**
     * Swing's GTK look and feel reads the GNOME Shell version and unboxes a null when GNOME_DESKTOP_SESSION_ID is set
     * but /usr/bin/gnome-shell is missing (Linux Mint Cinnamon, FA-91). That fails every Swing component, including the
     * startup error dialog. FileApex draws with Compose, so Swing only needs a look and feel that always initialises.
     */
    internal fun pinLinuxSwingLookAndFeel(isLinux: Boolean, read: (String) -> String?, write: (String, String) -> Unit) {
        if (!isLinux) return
        val metal = "javax.swing.plaf.metal.MetalLookAndFeel"
        if (read("swing.defaultlaf").isNullOrBlank()) write("swing.defaultlaf", metal)
        write("swing.systemlaf", metal)
    }

    /** X11 names the window after the main class, so the launcher's StartupWMClass never matches. Needs --add-opens for sun.awt.X11. */
    private fun configureLinuxWindowClass() {
        if (!DesktopPlatformPaths.isLinux()) return
        cancellableCatching("DesktopJvmStartup configureLinuxWindowClass") {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(null, LINUX_WINDOW_CLASS)
        }.onFailure { println("DesktopJvmStartup: window class not set - ${it.message}") }
    }

    private fun sanitizeTempDirectories() {
        if (!DesktopPlatformPaths.isWindows()) return
        val tmpDir = System.getProperty("java.io.tmpdir").orEmpty()
        val userHome = System.getProperty("user.home").orEmpty()
        if (tmpDir.contains("!") || tmpDir.contains("#") || userHome.contains("!") || userHome.contains("#")) {
            val programData = System.getenv("ProgramData")?.trim().takeIf { !it.isNullOrBlank() && !it.contains("!") && !it.contains("#") }
                ?: "C:\\ProgramData"
            val safeTemp = java.io.File(programData, "FileApex\\temp")
            cancellableCatching("DesktopJvmStartup sanitizeTempDirectories") {
                safeTemp.mkdirs()
                System.setProperty("java.io.tmpdir", safeTemp.absolutePath)
                System.setProperty("jna.tmpdir", safeTemp.absolutePath)
            }
        }
    }

    /**
     * Skiko's own default on Windows is Direct3D, which stretched the framebuffer during live resize with the Skiko
     * bundled until now (Skiko #923, Compose Multiplatform #2925), so the default stays OpenGL. The user can pick
     * Direct3D in Settings; the choice is read here, before any Compose or Skiko window exists. A renderer that did not
     * reach a first frame on this PC is skipped ([GraphicsFallback]); while one is unproven a [GraphicsWatcher] process
     * starts the app again if it dies without drawing.
     */
    private fun configureWindowsSkikoRendering(atSignIn: Boolean, args: List<String>) {
        if (!DesktopPlatformPaths.isWindows()) return
        val mode = WindowsGraphicsMode.load(DesktopPlatformPaths.applicationSupportDirectory())
        val start = GraphicsFallback.live.begin(mode, track = !atSignIn, pid = ProcessHandle.current().pid(), forced = System.getProperty("skiko.renderApi"))
        System.setProperty("skiko.renderApi", start.renderApi)
        if (!atSignIn && !start.proven && !start.exhausted) GraphicsWatcher.spawn(args)
    }
}
