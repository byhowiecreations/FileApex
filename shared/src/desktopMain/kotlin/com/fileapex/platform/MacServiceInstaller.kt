package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Turns the background service on or off for the signed-in user as a LaunchAgent in that user's own gui domain, never as a
 * system daemon. It runs the app executable with `--headless` at login and restarts it after a failure.
 */
class MacServiceInstaller(
    private val home: File,
    override val launcher: String?,
    private val uid: Long,
    private val run: (List<String>) -> Int
) : BackgroundServiceInstaller {
    val plistFile: File get() = File(home, "Library/LaunchAgents/$LABEL.plist")
    val logFile: File get() = File(home, "Library/Logs/FileApex/service.log")
    private val domain get() = "gui/$uid"
    private val target get() = "$domain/$LABEL"

    override fun isEnabled(): Boolean = plistFile.exists()

    override fun enable(startNow: Boolean): ServiceOutcome {
        val executable = launcher ?: return ServiceOutcome(false, "FileApex cannot tell which program to start. Run this from the installed FileApex app.")
        logFile.parentFile.mkdirs()
        writeAtomically(plistFile, plistText(executable, logFile.path))
        if (!startNow) return ServiceOutcome(true, "The FileApex service is enabled and starts with your next login.")
        if (run(listOf("launchctl", "bootstrap", domain, plistFile.path)) != 0 && run(listOf("launchctl", "print", target)) != 0) {
            return ServiceOutcome(false, "launchctl could not load the service.")
        }
        return ServiceOutcome(true, "The FileApex service is enabled and running.")
    }

    override fun disable(stopNow: Boolean): ServiceOutcome {
        if (!plistFile.exists()) return ServiceOutcome(true, "The FileApex service was not enabled.")
        if (stopNow) run(listOf("launchctl", "bootout", target))
        Files.deleteIfExists(plistFile.toPath())
        return ServiceOutcome(true, if (stopNow) "The FileApex service is disabled and stopped." else "The FileApex service will no longer start at login.")
    }

    override fun refresh() {
        val executable = launcher ?: return
        if (!plistFile.exists() || plistFile.readText() == plistText(executable, logFile.path)) return
        logFile.parentFile.mkdirs()
        writeAtomically(plistFile, plistText(executable, logFile.path))
    }

    override fun managerStartCommand(): List<String>? = if (plistFile.exists()) listOf("launchctl", "kickstart", target) else null

    override fun managerStartShell(): String = if (plistFile.exists()) "launchctl kickstart $target 2>/dev/null; " else ""

    override fun logsCommand(): List<String>? = if (logFile.isFile) listOf("tail", "-n", "200", logFile.path) else null

    private fun writeAtomically(target: File, text: String) {
        target.parentFile.mkdirs()
        if (target.isFile && target.readText() == text) return
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(text)
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val LABEL = "com.fileapex.service"

        fun plistText(launcher: String, logPath: String): String = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
                <key>Label</key>
                <string>$LABEL</string>
                <key>ProgramArguments</key>
                <array>
                    <string>${xml(launcher)}</string>
                    <string>${DesktopServiceMode.FLAG}</string>
                </array>
                <key>RunAtLoad</key>
                <true/>
                <key>KeepAlive</key>
                <dict>
                    <key>SuccessfulExit</key>
                    <false/>
                </dict>
                <key>ProcessType</key>
                <string>Background</string>
                <key>LimitLoadToSessionType</key>
                <string>Aqua</string>
                <key>StandardOutPath</key>
                <string>${xml(logPath)}</string>
                <key>StandardErrorPath</key>
                <string>${xml(logPath)}</string>
            </dict>
            </plist>

        """.trimIndent()

        private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        fun forThisUser(): MacServiceInstaller = MacServiceInstaller(
            File(System.getProperty("user.home").orEmpty()),
            DesktopServiceInstaller.resolveLauncher(System::getenv, System::getProperty),
            uid = com.sun.security.auth.module.UnixSystem().uid
        ) { args -> ProcessBuilder(args).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor() }
    }
}
