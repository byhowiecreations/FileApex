package com.fileapex.platform

import com.fileapex.security.tls.LinuxTlsVault
import com.fileapex.util.cancellableCatching
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class ServiceOutcome(val ok: Boolean, val message: String)

/** What the CLI, the Settings switch and the restart helper need from whichever service manager the platform has. */
interface BackgroundServiceInstaller {
    val launcher: String?
    fun isEnabled(): Boolean
    fun enable(startNow: Boolean = true): ServiceOutcome
    fun disable(stopNow: Boolean = true): ServiceOutcome
    fun refresh()

    /** Starts the enabled service through the platform's manager, or null when none is installed and the launcher is started directly. */
    fun managerStartCommand(): List<String>?

    /** The same start as a fragment of the restart helper's shell script, ending in `; `, or empty. */
    fun managerStartShell(): String

    /** Shows the service's recent output, or null when there is nothing but the app's own log. */
    fun logsCommand(): List<String>?

    companion object {
        fun forThisUser(): BackgroundServiceInstaller =
            if (DesktopPlatformPaths.desktopOs == DesktopPlatformPaths.DesktopOs.MacOs) MacServiceInstaller.forThisUser() else DesktopServiceInstaller.forThisUser()
    }
}

/**
 * Turns the background service on or off for the signed-in user, never as root. On systemd it is a user unit; on any other
 * init it is an autostart entry that starts the service when the desktop session does. Both run the launcher with
 * `--headless`. Enabling is refused while a key is still wrapped by the desktop keyring, because a service started before
 * login cannot open it.
 */
class DesktopServiceInstaller(
    private val configHome: File,
    private val appDataDirectory: File,
    override val launcher: String?,
    private val systemdPresent: () -> Boolean,
    private val run: (List<String>) -> Int
) : BackgroundServiceInstaller {
    val unitFile: File get() = File(configHome, "systemd/user/$UNIT")
    private val autostartFile: File get() = File(configHome, "autostart/$AUTOSTART")

    /** True while the unit (or, without systemd, the autostart entry) exists: the one record of "the service is on". */
    override fun isEnabled(): Boolean = unitFile.exists() || autostartFile.exists()

    /** [startNow] false only writes and enables the entry, for a window app that must not be shut out of its own database. */
    override fun enable(startNow: Boolean): ServiceOutcome {
        val executable = launcher ?: return ServiceOutcome(false, "FileApex cannot tell which program to start. Run this from the installed FileApex or from the AppImage.")
        if (keyringSealed()) {
            return ServiceOutcome(false, "Open FileApex once and close it, then run this again. The keys are being moved out of the desktop keyring so the service can start before you log in.")
        }
        return if (systemdPresent()) enableSystemd(executable, startNow) else enableAutostart(executable)
    }

    /** An update can change the unit (Type=notify came with the socket transport); a unit written by an older version is brought up to date before it is started. */
    override fun refresh() {
        val executable = launcher ?: return
        if (!unitFile.exists() || unitFile.readText() == unitText(executable)) return
        writeAtomically(unitFile, unitText(executable))
        run(listOf("systemctl", "--user", "daemon-reload"))
    }

    /** [stopNow] false only removes the entry, so the service whose window the person is using keeps running. */
    override fun disable(stopNow: Boolean): ServiceOutcome {
        if (unitFile.exists()) {
            val disable = if (stopNow) listOf("systemctl", "--user", "disable", "--now", UNIT) else listOf("systemctl", "--user", "disable", UNIT)
            if (run(disable) != 0) return ServiceOutcome(false, "systemctl could not disable the service.")
            Files.deleteIfExists(unitFile.toPath())
            run(listOf("systemctl", "--user", "daemon-reload"))
            return ServiceOutcome(true, "The FileApex service is disabled and stopped.")
        }
        if (autostartFile.exists()) {
            Files.deleteIfExists(autostartFile.toPath())
            return ServiceOutcome(true, "The FileApex service will no longer start with your session.")
        }
        return ServiceOutcome(true, "The FileApex service was not enabled.")
    }

    override fun managerStartCommand(): List<String>? = if (unitFile.exists()) listOf("systemctl", "--user", "start", UNIT) else null

    override fun managerStartShell(): String = if (unitFile.exists()) "systemctl --user start $UNIT 2>/dev/null; " else ""

    override fun logsCommand(): List<String>? =
        if (unitFile.exists()) listOf("journalctl", "--user", "-u", UNIT, "-n", "200", "--no-pager") else null

    private fun enableSystemd(executable: String, startNow: Boolean): ServiceOutcome {
        writeAtomically(unitFile, unitText(executable))
        if (run(listOf("systemctl", "--user", "daemon-reload")) != 0) return ServiceOutcome(false, "systemctl could not reload the user units.")
        val enable = if (startNow) listOf("systemctl", "--user", "enable", "--now", UNIT) else listOf("systemctl", "--user", "enable", UNIT)
        if (run(enable) != 0) return ServiceOutcome(false, "systemctl could not enable ${if (startNow) "and start " else ""}the service.")
        if (!startNow) return ServiceOutcome(true, "The FileApex service is enabled and starts with your next start of FileApex.")
        return ServiceOutcome(true, "The FileApex service is enabled and running. To keep it running when nobody is logged in: loginctl enable-linger \$USER")
    }

    private fun enableAutostart(executable: String): ServiceOutcome {
        writeAtomically(autostartFile, autostartText(executable))
        return ServiceOutcome(true, "This system has no systemd. The FileApex service will start with your next login. To start it now: fileapex service start")
    }

    private fun keyringSealed(): Boolean = listOf("tls_identity.v1", "signing_key.v1").any { name ->
        val head = cancellableCatching("DesktopServiceInstaller: reading a sealed file header") {
            val file = File(appDataDirectory, "tls/$name")
            if (file.isFile) file.inputStream().use { it.readNBytes(2) } else ByteArray(0)
        }.getOrDefault(ByteArray(0))
        head.size == 2 && head[0].toInt() == LinuxTlsVault.SCHEME && head[1] == LinuxTlsVault.KIND_KEYRING
    }

    private fun writeAtomically(target: File, text: String) {
        target.parentFile.mkdirs()
        if (target.isFile && target.readText() == text) return
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(text)
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val UNIT = "fileapex.service"
        const val AUTOSTART = "fileapex-service.desktop"

        /**
         * Exit codes 2 (not supported here) and 3 (a window app already owns FileApex) are final: restarting cannot fix them.
         * KillMode=mixed signals only the JVM on stop: an AppImage's mount helper gets the same SIGTERM under the default
         * mode, unmounts the image at once, and the JVM dies with SIGBUS while it shuts down. 143 is the JVM's exit for SIGTERM.
         */
        fun unitText(launcher: String): String = """
            [Unit]
            Description=FileApex background service
            After=network-online.target
            Wants=network-online.target

            [Service]
            Type=notify
            NotifyAccess=all
            TimeoutStartSec=120
            ExecStart=${quoted(launcher)} ${DesktopServiceMode.FLAG}
            Restart=on-failure
            RestartSec=5
            RestartPreventExitStatus=2 3
            TimeoutStopSec=15
            KillMode=mixed
            SuccessExitStatus=143

            [Install]
            WantedBy=default.target

        """.trimIndent()

        private fun autostartText(launcher: String): String = """
            [Desktop Entry]
            Type=Application
            Name=FileApex service
            Exec=${quoted(launcher)} ${DesktopServiceMode.FLAG}
            NoDisplay=true
            X-GNOME-Autostart-enabled=true

        """.trimIndent()

        private fun quoted(path: String): String =
            "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"").replace("%", "%%") + "\""

        fun resolveLauncher(env: (String) -> String?, property: (String) -> String?): String? =
            env("APPIMAGE")?.takeIf { it.isNotBlank() } ?: property("jpackage.app-path")?.takeIf { it.isNotBlank() }

        /** Real wiring: systemd is the init when its runtime directory exists. */
        fun forThisUser(): DesktopServiceInstaller {
            val home = File(System.getProperty("user.home").orEmpty())
            val config = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".config")
            return DesktopServiceInstaller(
                config, DesktopPlatformPaths.applicationSupportDirectory(), resolveLauncher(System::getenv, System::getProperty),
                { File("/run/systemd/system").isDirectory }
            ) { args -> ProcessBuilder(args).inheritIO().start().waitFor() }
        }
    }
}
