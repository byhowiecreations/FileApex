package com.fileapex.cli

import com.fileapex.cli.ipc.CliIpcClient
import com.fileapex.platform.DesktopHeadless
import com.fileapex.platform.DesktopLifecycleLog
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.BackgroundServiceInstaller
import com.fileapex.platform.DesktopServiceMode
import java.io.File

/** `fileapex service ...` as the CLI process runs it: set up the service, or ask the running app about itself. */
class CliServiceCommand(
    private val installer: BackgroundServiceInstaller,
    private val forward: (List<String>) -> Int?,
    private val startService: () -> Boolean,
    private val logs: () -> Int,
    private val out: (String) -> Unit = ::println,
    private val err: (String) -> Unit = System.err::println
) {
    fun run(args: List<String>): Int = when (args.firstOrNull()?.lowercase()) {
        "enable" -> report(installer.enable())
        "disable" -> report(installer.disable())
        "status" -> forward(listOf("service", "status")) ?: run { out("FileApex is not running."); 3 }
        "stop" -> forward(listOf("service", "stop")) ?: run { out("FileApex is not running."); 0 }
        "start" -> if (forward(listOf("service", "status")) != null) {
            out("FileApex is already running.")
            0
        } else if (startService()) {
            out("Starting the FileApex service.")
            0
        } else {
            err("The FileApex service could not be started.")
            1
        }
        "logs" -> logs()
        else -> {
            err("Usage: fileapex service enable | disable | start | stop | status | logs")
            2
        }
    }

    private fun report(outcome: com.fileapex.platform.ServiceOutcome): Int {
        if (outcome.ok) out(outcome.message) else err(outcome.message)
        return if (outcome.ok) 0 else 1
    }

    companion object {
        private const val TAIL_LINES = 200

        fun forThisUser(cwd: String): CliServiceCommand {
            val installer = BackgroundServiceInstaller.forThisUser()
            return CliServiceCommand(
                installer = installer,
                forward = { args -> CliIpcClient.forwardCommand(args, cwd) },
                startService = { startDetached(installer) },
                logs = { showLogs(installer) }
            )
        }

        private fun startDetached(installer: BackgroundServiceInstaller): Boolean {
            installer.refresh()
            val managerCommand = installer.managerStartCommand()
            val command = when {
                managerCommand != null -> managerCommand
                installer.launcher != null -> listOfNotNull("setsid".takeIf { DesktopPlatformPaths.desktopOs == DesktopPlatformPaths.DesktopOs.Linux }, installer.launcher, DesktopServiceMode.FLAG)
                else -> return false
            }
            val process = ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            return managerCommand == null || process.waitFor() == 0
        }

        private fun showLogs(installer: BackgroundServiceInstaller): Int {
            installer.logsCommand()?.let { return ProcessBuilder(it).inheritIO().start().waitFor() }
            val log = File(DesktopPlatformPaths.applicationSupportDirectory(), DesktopLifecycleLog.LOG_NAME)
            if (!log.isFile) { System.err.println("There is no FileApex log yet."); return 1 }
            log.readLines().takeLast(TAIL_LINES).forEach(::println)
            return 0
        }
    }
}

/** The running app's side of `service status` and `service stop`: a background service can be stopped from the CLI, a window app cannot. */
object CliServiceOwner {
    fun run(
        args: List<String>,
        service: DesktopHeadless?,
        pendingUpdateVersion: () -> String? = { com.fileapex.update.AppUpdateCoordinator.pendingUpdate.value?.remoteVersion },
        out: (String) -> Unit
    ): Int = when (args.firstOrNull()?.lowercase()) {
        "status" -> {
            out(if (service != null) "FileApex is running as a background service." else "FileApex is running with a window, not as a background service.")
            pendingUpdateVersion()?.let { out("Update $it is available. Nothing installs on its own: open the FileApex window to install it.") }
            0
        }
        "stop" -> if (service != null) {
            out("Stopping the FileApex service.")
            service.requestStop()
            0
        } else {
            out("FileApex is running with a window. Quit it from the app; only the background service can be stopped here.")
            1
        }
        else -> {
            out("Usage: fileapex service status | stop")
            2
        }
    }
}
