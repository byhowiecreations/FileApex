package com.fileapex.platform

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

/**
 * The jpackage Windows launcher converts each argument to the ANSI code page before the JVM sees it (`tstrings::toACP` in
 * `JvmLauncher.cpp`), so a character the code page cannot hold arrives as `?` or a look-alike letter. The process's own
 * UTF-16 command line keeps the real text, parsed by the same `CommandLineToArgvW` the launcher uses.
 */
object DesktopLaunchArguments {
    fun forThisProcess(codePage: Array<String>): Array<String> =
        if (DesktopPlatformPaths.isWindows()) resolve(codePage, System.getProperty("jpackage.app-path"), ::readWindowsCommandLine) else codePage

    /** Uses [commandLine] minus the launcher's own entry only in a packaged launch whose entries line up with [codePage]. */
    fun resolve(codePage: Array<String>, launcherPath: String?, commandLine: () -> List<String>?): Array<String> {
        if (launcherPath.isNullOrBlank()) return codePage
        val all = commandLine() ?: return codePage
        if (all.size != codePage.size + 1) return codePage
        return all.drop(1).toTypedArray()
    }

    private fun readWindowsCommandLine(): List<String>? {
        val kernel = try { Native.load("kernel32", Kernel32::class.java) } catch (e: LinkageError) {
            println("DesktopLaunchArguments: kernel32 unavailable :: ${e::class.simpleName}"); return null
        }
        val shell = try { Native.load("shell32", Shell32::class.java) } catch (e: LinkageError) {
            println("DesktopLaunchArguments: shell32 unavailable :: ${e::class.simpleName}"); return null
        }
        val line = kernel.GetCommandLineW() ?: return null
        val count = IntByReference()
        val argv = shell.CommandLineToArgvW(line, count) ?: return null
        return try {
            argv.getPointerArray(0, count.value).map { it.getWideString(0) }
        } finally {
            kernel.LocalFree(argv)
        }
    }

    private interface Kernel32 : StdCallLibrary {
        fun GetCommandLineW(): Pointer?
        fun LocalFree(memory: Pointer?): Pointer?
    }

    private interface Shell32 : StdCallLibrary {
        fun CommandLineToArgvW(commandLine: Pointer, count: IntByReference): Pointer?
    }
}
