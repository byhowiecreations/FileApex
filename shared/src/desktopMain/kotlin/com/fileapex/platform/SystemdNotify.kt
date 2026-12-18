package com.fileapex.platform

import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Tells systemd the service is ready, so `systemctl start` returns only once the CLI socket answers. The JDK cannot send a
 * datagram to a Unix socket, so the systemd-notify tool does it; the unit sets NotifyAccess=all because it is not the main process.
 */
object SystemdNotify {
    private const val TIMEOUT_SECONDS = 5L

    fun ready(env: (String) -> String? = System::getenv, run: (List<String>) -> Int = ::runCommand): Boolean {
        if (env("NOTIFY_SOCKET").isNullOrBlank()) return false
        return try { run(listOf("systemd-notify", "--ready")) == 0 }
        catch (e: IOException) {
            println("SystemdNotify: readiness not sent :: ${e::class.simpleName}")
            false
        }
    }

    private fun runCommand(command: List<String>): Int {
        val process = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) { process.destroyForcibly(); throw IOException("systemd-notify did not finish") }
        return process.exitValue()
    }
}
