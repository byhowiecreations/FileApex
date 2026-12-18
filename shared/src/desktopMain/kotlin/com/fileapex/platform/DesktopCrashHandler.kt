package com.fileapex.platform

import com.fileapex.util.AddressRedaction
import com.fileapex.update.FileApexAppVersion
import com.fileapex.util.cancellableCatching
import java.io.File
import kotlin.text.Charsets
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.swing.JOptionPane

/**
 * Handles early startup uncaught exceptions by capturing telemetry and writing
 * a clear, human-readable diagnostic crash log directly to the user's Desktop. Every crash is appended to that one file.
 */
object DesktopCrashHandler {
    private const val DIALOG_DETAIL_MAX = 160
    private const val MAX_LOG_BYTES = 1_000_000L
    private var isInstalled = false

    /** True in the background service: no Desktop file and no dialog, the crash goes to the lifecycle log and stderr (journal). */
    @Volatile var windowless = false

    /**
     * Set once the window takes input. A modal dialog raised from the event thread of a running window can stay unmapped on some
     * Wayland compositors and leaves the whole UI looking frozen, so after this only the Desktop log records a crash.
     */
    @Volatile var startupComplete = false

    internal val defaultDialog: (String, String) -> Unit = { message, title ->
        JOptionPane.showMessageDialog(null, message, title, JOptionPane.ERROR_MESSAGE)
    }
    @Volatile internal var showDialog: (String, String) -> Unit = defaultDialog

    fun install() {
        if (isInstalled) return
        isInstalled = true

        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                handleCrash(thread, throwable)
            } finally {
                originalHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun handleCrash(thread: Thread, throwable: Throwable) {
        if (windowless) {
            DesktopLifecycleLog.logFailure("service crash on ${thread.name}", throwable)
            System.err.println("FileApex service crashed: ${throwable::class.java.name}")
            return
        }
        val logFile = writeCrashLogToDesktop(thread, throwable)
        if (startupComplete) {
            System.err.println("FileApex crashed on ${thread.name}: ${throwable::class.java.name}, details in ${logFile.name}")
            return
        }
        showCrashDialog(logFile, throwable)
    }

    private fun writeCrashLogToDesktop(thread: Thread, throwable: Throwable): File {
        val desktopDir = DesktopPlatformPaths.userDesktopDirectory()
        val targetLogFile = File(desktopDir, "FileApex-error.log")

        // Prefer a single Desktop log; remove a mistaken home-folder copy from older builds.
        cancellableCatching("DesktopCrashHandler writeCrashLogToDesktop") {
            val homeMistaken = File(System.getProperty("user.home").orEmpty(), "FileApex-error.log")
            if (homeMistaken.isFile && homeMistaken.canonicalFile != targetLogFile.canonicalFile) {
                homeMistaken.delete()
            }
        }

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val stackTraceString = AddressRedaction.redact(sw.toString())

        val timeStampReadable = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

        val logContent = buildString {
            appendLine("================================================================================")
            appendLine("                      FILEAPEX EARLY STARTUP ERROR LOG                         ")
            appendLine("================================================================================")
            appendLine("Timestamp:     $timeStampReadable")
            appendLine("App Version:   v${FileApexAppVersion.NAME} (Code: ${FileApexAppVersion.CODE})")
            appendLine("OS Name:       ${System.getProperty("os.name")}")
            appendLine("OS Arch:       ${System.getProperty("os.arch")}")
            appendLine("OS Version:    ${System.getProperty("os.version")}")
            appendLine("Java Vendor:   ${System.getProperty("java.vendor")}")
            appendLine("Java Version:  ${System.getProperty("java.version")}")
            appendLine("Java Home:     ${System.getProperty("java.home")}")
            appendLine("Thread Name:   ${thread.name}")
            appendLine("--------------------------------------------------------------------------------")
            appendLine("EXCEPTION DETAILS")
            appendLine("--------------------------------------------------------------------------------")
            appendLine("Exception Class: ${throwable::class.qualifiedName ?: throwable::class.java.name}")
            appendLine("Message:         ${throwable.message?.let { shortened(AddressRedaction.redact(it)) } ?: "(No exception message)"}")
            appendLine("--------------------------------------------------------------------------------")
            appendLine("STACK TRACE")
            appendLine("--------------------------------------------------------------------------------")
            appendLine(stackTraceString.trimEnd())
            appendLine("--------------------------------------------------------------------------------")
            appendLine("SYSTEM PROPERTIES & ENVIRONMENT")
            appendLine("--------------------------------------------------------------------------------")
            appendLine("skiko.renderApi = ${System.getProperty("skiko.renderApi") ?: "(not set)"}")
            appendLine("================================================================================")
        }

        cancellableCatching("DesktopCrashHandler writeCrashLogToDesktop 2") {
            if (targetLogFile.isFile && targetLogFile.length() > MAX_LOG_BYTES) targetLogFile.delete()
            targetLogFile.appendText(logContent, Charsets.UTF_8)
        }

        return targetLogFile
    }

    private fun shortened(text: String): String {
        val oneLine = text.replace('\n', ' ')
        return if (oneLine.length <= DIALOG_DETAIL_MAX) oneLine else oneLine.take(DIALOG_DETAIL_MAX) + "... (full text in the log)"
    }

    private fun showCrashDialog(logFile: File, throwable: Throwable) {
        val detailMessage = throwable.message?.takeIf { it.isNotBlank() }?.let(::shortened)
            ?: throwable::class.simpleName
            ?: crashCopy("crash_unknown_error", "Unknown error")
        val dialogMessage = crashCopy(
            "crash_startup_body",
            "FileApex encountered a critical startup error:\n$detailMessage\n\nA detailed diagnostic log has been saved to your Desktop:\n${logFile.absolutePath}",
            detailMessage,
            logFile.absolutePath
        )
        val dialogTitle = crashCopy("crash_startup_title", "FileApex Startup Error")

        cancellableCatching("DesktopCrashHandler showCrashDialog") {
            showDialog(dialogMessage, dialogTitle)
        }.onFailure {
            System.err.println("FileApex Error Log generated: ${logFile.name}")
            System.err.println(dialogMessage)
        }
    }

    private fun crashCopy(key: String, fallback: String, vararg args: Any): String {
        return cancellableCatching("DesktopCrashHandler crashCopy") { com.fileapex.i18n.AppI18n.t(key, *args) }.getOrDefault(fallback)
    }
}
