package com.fileapex.platform

import java.io.File
import java.io.IOException

/** Looks for the JVM's own crash report of a dead process and keeps a copy where the user's logs are. */
object CrashReportFinder {
    fun collect(pid: Long, searched: List<File>, appData: File): String? {
        val name = "hs_err_pid$pid.log"
        val report = searched.map { File(it, name) }.firstOrNull { it.isFile } ?: return null
        return try {
            val lines = report.readLines()
            appData.mkdirs()
            report.copyTo(File(appData, name), overwrite = true)
            val frame = lines.dropWhile { !it.contains("Problematic frame") }.drop(1).firstOrNull()?.trimStart('#', ' ').orEmpty()
            "JVM crash report $name, problematic frame: ${frame.ifBlank { "not stated" }}"
        } catch (error: IOException) {
            "JVM crash report $name exists but could not be read"
        }
    }
}

/**
 * A second, short-lived FileApex process started next to a start whose renderer is not proven yet. When the first process
 * dies before it drew a frame (a native crash leaves no Kotlin trace), this one counts the failure and starts the app again,
 * which then takes the next renderer from [GraphicsFallback].
 */
class GraphicsWatcher(
    private val fallback: GraphicsFallback,
    private val isAlive: (Long) -> Boolean,
    private val relaunch: (List<String>) -> Unit,
    private val record: (String) -> Unit,
    private val now: () -> Long,
    private val sleep: (Long) -> Unit,
    private val timeoutMs: Long,
    private val pollMs: Long,
    private val crashReport: (Long) -> String?,
) {
    fun watch(pid: Long, args: List<String>) {
        val deadline = now() + timeoutMs
        while (now() < deadline) {
            if (!fallback.isPending(pid)) return
            if (!isAlive(pid)) {
                record("graphics watcher: process died before its first frame")
                if (!fallback.settleDeadProcess(pid)) return
                crashReport(pid)?.let(record)
                if (fallback.allFailed()) record("graphics watcher: no renderer left to try")
                else {
                    record("graphics watcher: starting the app again with the next renderer")
                    relaunch(args)
                }
                return
            }
            sleep(pollMs)
        }
        record("graphics watcher: the first frame was still pending after ${timeoutMs / 1000}s, leaving the app alone")
    }

    companion object {
        const val FLAG = "--graphics-watch"
        private const val TIMEOUT_MS = 60_000L
        private const val POLL_MS = 250L

        /** `--graphics-watch <pid> <original arguments...>` */
        fun parse(args: Array<String>): Pair<Long, List<String>>? {
            if (args.firstOrNull() != FLAG) return null
            val pid = args.getOrNull(1)?.toLongOrNull() ?: return null
            return pid to args.drop(2)
        }

        /** The packaged launcher's entry for the watcher process; it never opens the app's own files. */
        fun runIfRequested(codePageArgs: Array<String>): Boolean {
            if (codePageArgs.firstOrNull() != FLAG) return false
            val (pid, original) = parse(DesktopLaunchArguments.forThisProcess(codePageArgs)) ?: return false
            val executable = ProcessHandle.current().info().command().orElse(null) ?: return true
            val dirs = listOfNotNull(
                System.getProperty("user.dir")?.let(::File),
                System.getProperty("java.io.tmpdir")?.let(::File),
                File(executable).parentFile,
            )
            GraphicsWatcher(
                fallback = GraphicsFallback.live,
                isAlive = { ProcessHandle.of(it).map { handle -> handle.isAlive }.orElse(false) },
                relaunch = { relaunchArgs ->
                    try { ProcessBuilder(listOf(executable) + relaunchArgs).start() } catch (error: IOException) { DesktopLifecycleLog.log("graphics watcher: relaunch failed :: ${error::class.simpleName}") }
                },
                record = DesktopLifecycleLog::log,
                now = System::currentTimeMillis,
                sleep = Thread::sleep,
                timeoutMs = TIMEOUT_MS,
                pollMs = POLL_MS,
                crashReport = { CrashReportFinder.collect(it, dirs, DesktopPlatformPaths.applicationSupportDirectory()) },
            ).watch(pid, original)
            return true
        }

        fun spawn(originalArgs: List<String>) {
            val executable = ProcessHandle.current().info().command().orElse(null) ?: return
            try {
                ProcessBuilder(listOf(executable, FLAG, ProcessHandle.current().pid().toString()) + originalArgs)
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            } catch (error: IOException) {
                DesktopLifecycleLog.log("graphics watcher: not started :: ${error::class.simpleName}")
            }
        }
    }
}
