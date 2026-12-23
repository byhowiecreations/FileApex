package com.fileapex.tailscale

import com.fileapex.io.File
import com.fileapex.platform.appSupportDirectory

actual fun holdTailscaleProcess() {}

actual fun openTailscaleLoginInBrowser(url: String) {}

actual fun returnToAppAfterTailscaleLogin() {}

actual fun tailscaleNodeStateFile(): File = File(File(appSupportDirectory()), "tailscale-node-state.json")

actual fun embeddedTsnetEngine(): TailscaleUserspaceEngine = UnavailableTailnetEngine

/** The tailnet node is not part of the iOS app: every call is safe, and starting reports why it cannot run. */
private object UnavailableTailnetEngine : TailscaleUserspaceEngine {
    override suspend fun start(authKey: String): TailscaleLinkSnapshot = throw UnsupportedOperationException("tailnet_unavailable_on_ios")
    override suspend fun stop() {}
    override suspend fun clearState() {}
    override suspend fun logout(): String? = "tailnet_unavailable_on_ios"
    override fun poll(): TailscaleLinkSnapshot = TailscaleLinkSnapshot(TailscalePhase.Down)
    override fun activeConnections(): Int = 0
    override fun tailnetPeersJson(): String? = "[]"
    override fun setForwardPort(port: Int) {}
}
