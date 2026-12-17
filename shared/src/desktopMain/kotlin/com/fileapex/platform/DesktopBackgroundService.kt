package com.fileapex.platform

import com.fileapex.util.cancellableCatching

/** Closes the window app on request from shared code; the window registers how while it runs. */
object DesktopAppQuit {
    @Volatile var handler: (() -> Unit)? = null
}

/**
 * The Settings switch for the background service. The service entry (unit or autostart file) is the only record of the
 * choice. A window app cannot turn into the service while it owns the database, so switching on from one only writes
 * the entry; [restartNow] hands over by waiting for this process to end, starting the unit and asking it for the window.
 */
class DesktopBackgroundService(
    private val installer: DesktopServiceInstaller,
    private val runsAsService: () -> Boolean,
    private val pid: () -> Long,
    private val spawn: (List<String>) -> Boolean,
    private val quit: () -> Unit
) : BackgroundServiceControl.Handler {
    override fun isOn(): Boolean = installer.isEnabled()

    override fun setOn(on: Boolean): BackgroundServiceChange {
        if (!on) {
            val outcome = installer.disable(stopNow = false)
            return if (outcome.ok) BackgroundServiceChange.Applied else BackgroundServiceChange.Failed(outcome.message)
        }
        val outcome = installer.enable(startNow = runsAsService())
        return when {
            !outcome.ok -> BackgroundServiceChange.Failed(outcome.message)
            runsAsService() -> BackgroundServiceChange.Applied
            else -> BackgroundServiceChange.NeedsRestart
        }
    }

    override fun restartNow(): Boolean {
        val launcher = installer.launcher ?: return false
        // Without the wait the launch can reach a unit that has not published itself yet, and then becomes the service instead of it.
        val start = if (installer.unitFile.exists()) {
            "systemctl --user start ${DesktopServiceInstaller.UNIT} 2>/dev/null; " +
                "n=0; until \"\$0\" service status >/dev/null 2>&1 || [ \$n -ge $READY_TRIES ]; do n=\$((n+1)); sleep 0.5; done; "
        } else ""
        // The launcher is passed as $0, never spliced into the script text.
        // An AppImage run leaves LD_LIBRARY_PATH and APPDIR pointing into its own mount, which is gone once this process ends; a launcher that inherits them cannot start.
        val script = "unset LD_LIBRARY_PATH APPDIR ARGV0 OWD; while kill -0 ${pid()} 2>/dev/null; do sleep 0.2; done; ${start}exec \"\$0\""
        if (!spawn(listOf("/bin/sh", "-c", script, launcher))) return false
        quit()
        return true
    }

    companion object {
        private const val READY_TRIES = 30

        fun forThisProcess(): DesktopBackgroundService = DesktopBackgroundService(
            DesktopServiceInstaller.forThisUser(),
            runsAsService = { DesktopHeadless.active != null },
            pid = { ProcessHandle.current().pid() },
            spawn = { command ->
                cancellableCatching("DesktopBackgroundService: starting the restart helper") {
                    ProcessBuilder(listOf("setsid") + command)
                        .redirectInput(java.io.File("/dev/null"))
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectErrorStream(true)
                        .start()
                }.isSuccess
            },
            quit = { DesktopAppQuit.handler?.invoke() }
        )
    }
}
