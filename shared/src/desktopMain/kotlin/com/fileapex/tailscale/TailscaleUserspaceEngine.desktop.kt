package com.fileapex.tailscale

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.platform.DesktopLifecycleLog
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.util.cancellableCatching
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun tailscaleUserspaceStateDir(): File =
    File(DesktopPlatformPaths.applicationSupportDirectory(), "tsnet").apply { mkdirs() }

/** The browser extension's native messaging helper, shipped beside the tailnet helper in every package. */
internal fun nativeHostHelper(): File? {
    val name = if (DesktopPlatformPaths.isWindows()) "fileapex-host.exe" else "fileapex-host"
    return TsnetHelper.executable()?.parentFile?.resolve(name)?.takeIf { it.isFile }
}

/** The tailnet node runs in a process of its own, so a fatal error of the Go runtime ends that process and not the app. */
private object TsnetHelper {
    private const val START_TIMEOUT_MS = 120_000L
    private const val QUICK_TIMEOUT_MS = 8_000L

    val client = TsnetHelperClient(
        spawn = ::spawnProcess,
        note = DesktopLifecycleLog::log,
        defaultTimeoutMs = START_TIMEOUT_MS
    )

    private fun platform(): TsnetHelperLocator.Platform = when {
        DesktopPlatformPaths.isWindows() -> TsnetHelperLocator.Platform.WINDOWS
        DesktopPlatformPaths.isLinux() -> TsnetHelperLocator.Platform.LINUX
        else -> TsnetHelperLocator.Platform.MAC
    }

    fun executable(): File? = TsnetHelperLocator.resolve(
        platform(),
        resourcesDir = System.getProperty("compose.application.resources.dir"),
        command = ProcessHandle.current().info().command().orElse(null),
        userDir = System.getProperty("user.dir") ?: "."
    )

    private fun spawnProcess(): TsnetHelperProcess? {
        val exe = executable() ?: return null
        if (!exe.canExecute()) exe.setExecutable(true)
        val process = try {
            ProcessBuilder(exe.absolutePath)
                .directory(tailscaleUserspaceStateDir())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (error: java.io.IOException) {
            DesktopLifecycleLog.log("tsnet: helper did not start :: ${error::class.simpleName}")
            return null
        }
        WindowsJobObject.adopt(process.pid())
        return TsnetHelperProcess(
            input = process.inputStream,
            output = process.outputStream,
            waitFor = process::waitFor,
            destroy = { process.destroyForcibly() }
        )
    }

    fun quick(op: String, fields: Map<String, Any> = emptyMap()): TsnetReply? = client.call(op, fields, QUICK_TIMEOUT_MS)
}

private class DesktopEmbeddedTsnetEngine : TailscaleUserspaceEngine {
    override suspend fun start(authKey: String): TailscaleLinkSnapshot = withContext(Dispatchers.IO) {
        if (TsnetHelper.executable() == null) {
            return@withContext evaluateTsnetBringUp(authKey = authKey, nativeLinked = false, tailnetIp = "")
        }
        val identity = cancellableCatching("TailscaleUserspaceEngine.desktop: loadLocalIdentity") { loadLocalIdentity() }.getOrNull()
        val reply = TsnetHelper.client.call(
            "start",
            mapOf(
                "authKey" to authKey.trim(),
                "dir" to tailscaleUserspaceStateDir().absolutePath,
                "hostname" to tailscaleConsoleHostname(identity?.deviceName.orEmpty(), identity?.deviceId.orEmpty()),
                "sharePort" to (identity?.sharePort ?: LocalIdentity.DEFAULT_SHARE_PORT)
            ),
            spawnIfNeeded = true
        )
        if (reply == null) {
            return@withContext tailscaleStartFailure(helperFailureDetail())
        }
        if (!reply.ok) {
            return@withContext tailscaleStartFailure(reply.err.ifBlank { "start_failed" })
        }
        snapshotFromBackend(reply.backend, reply.keyExpired, reply.ip).copy(authUrl = reply.authUrl)
    }

    private fun helperFailureDetail(): String =
        TsnetHelper.client.lastExitCode()?.let { "tsnet_helper_exited_$it" } ?: "tsnet_helper_unavailable"

    override fun poll(): TailscaleLinkSnapshot {
        if (!TsnetHelper.client.running()) {
            val detail = TsnetHelper.client.lastExitCode()?.let { "tsnet_helper_exited_$it" } ?: "tsnet_not_linked"
            return TailscaleLinkSnapshot(TailscalePhase.Down, detail = detail)
        }
        val reply = TsnetHelper.quick("poll")
            ?: return TailscaleLinkSnapshot(TailscalePhase.Down, detail = helperFailureDetail())
        return snapshotFromBackend(reply.backend, reply.keyExpired, reply.ip).copy(authUrl = reply.authUrl)
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        if (TsnetHelper.client.running()) {
            TsnetHelper.quick("stop")
            TsnetHelper.client.shutdown()
        }
    }

    override suspend fun clearState() = withContext(Dispatchers.IO) {
        val dir = tailscaleUserspaceStateDir()
        if (TsnetHelper.client.running() && TsnetHelper.quick("clearState", mapOf("dir" to dir.absolutePath))?.ok == true) {
            return@withContext
        }
        dir.listFiles()?.forEach { child -> child.deleteRecursively() }
    }

    override suspend fun logout(): String? = withContext(Dispatchers.IO) {
        if (TsnetHelper.quick("logout")?.ok == true) null else "sign_out_failed"
    }

    override fun activeConnections(): Int = TsnetHelper.quick("activeConns")?.num ?: 0

    override fun tailnetPeersJson(): String? {
        val reply = TsnetHelper.quick("peers") ?: return null
        return if (reply.ok) reply.text.ifBlank { "[]" } else null
    }

    /** A fresh helper gets the port before its start; a running one is told now. */
    override fun setForwardPort(port: Int) {
        TsnetHelper.client.rememberForwardPort(port)
        TsnetHelper.quick("forwardPort", mapOf("port" to port))
    }
}

internal fun tailscaleLoopbackOrNull(host: String, port: Int): TailscaleLoopbackDial? {
    if (!usesUserspaceDial(host, TailscaleNodeRuntime.state.value.phase)) return null
    val route = com.fileapex.security.tls.PeerTlsRoutes.lookup(host.trim(), port) ?: return null
    val localPort = TsnetHelper.quick("loopback", mapOf("host" to host.trim(), "port" to port))?.takeIf { it.ok }?.port ?: return null
    val token = TsnetHelper.quick("token")?.takeIf { it.ok }?.text.orEmpty()
    if (localPort <= 0 || token.isEmpty()) return null
    com.fileapex.security.tls.PeerTlsRoutes.viaTailnetPipe(localPort, route, token)
    return TailscaleLoopbackDial(host = "127.0.0.1", port = localPort, token = "")
}

/** Kept for TailscaleDialPathTest: proves a disabled switch never starts the helper process. */
internal fun tsnetHelperRunning(): Boolean = TsnetHelper.client.running()

actual fun tailscaleNodeStateFile(): File = File(tailscaleUserspaceStateDir(), "tailscaled.state")

actual fun holdTailscaleProcess() = Unit

actual fun openTailscaleLoginInBrowser(url: String) {
    com.fileapex.platform.PlatformClipboard.openUrlInDefaultBrowser(url)
}

actual fun returnToAppAfterTailscaleLogin() {
    if (com.fileapex.platform.DesktopPlatformPaths.isMacOs()) {
        com.fileapex.platform.DesktopMacTrayCoordinator.showMainWindow()
    }
}

actual fun embeddedTsnetEngine(): TailscaleUserspaceEngine = DesktopEmbeddedTsnetEngine()
