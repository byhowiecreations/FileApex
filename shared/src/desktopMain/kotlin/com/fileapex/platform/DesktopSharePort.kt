package com.fileapex.platform

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.identity.storeLocalSharePort
import com.fileapex.network.ServerLifecycleManager
import java.net.InetSocketAddress
import java.net.ServerSocket

/** The port this desktop serves on: kept in the identity file, redrawn at random when the stored port is taken. */
object DesktopSharePort {
    private const val MIN_PORT = 1024
    private const val MAX_PORT = 65534

    /** Below the ports an OS hands out to outgoing connections (Linux from 32768, Windows and macOS from 49152) and away from the common defaults. */
    val RANDOM_RANGE = 20_000..31_999
    private const val DRAW_ATTEMPTS = 50

    /** A random free port with a free neighbour, which is the TLS front's first choice; null when 50 draws found none. */
    fun drawOrNull(avoid: Int? = null, canBind: (Int) -> Boolean = { canBind(it, com.fileapex.network.LanInterfaceBinding.shareServerListenHost()) }): Int? {
        repeat(DRAW_ATTEMPTS) {
            val candidate = RANDOM_RANGE.random()
            if (candidate != avoid && canBind(candidate) && canBind(candidate + 1)) return candidate
        }
        return null
    }

    /** A port for a new install: random, so that no two programs or devices share a default, and free right now. */
    fun randomPort(canBind: (Int) -> Boolean = { canBind(it, com.fileapex.network.LanInterfaceBinding.shareServerListenHost()) }): Int =
        drawOrNull(canBind = canBind) ?: LocalIdentity.DEFAULT_SHARE_PORT

    /** A new install and an updated one alike: with no stored port a random one is drawn once, then kept. */
    fun firstPortOrNull(storedPort: String?, draw: () -> Int): Int? =
        if (storedPort.isNullOrBlank()) draw() else null

    fun isValid(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    fun parse(raw: String?): Int =
        raw?.trim()?.toIntOrNull()?.takeIf(::isValid) ?: LocalIdentity.DEFAULT_SHARE_PORT

    fun canBind(port: Int, host: String): Boolean =
        try {
            ServerSocket().use { socket ->
                // The server's own default: connections left in TIME_WAIT by the last run must not make the port look taken.
                socket.bind(InetSocketAddress(host, port))
            }
            true
        } catch (_: java.io.IOException) {
            false
        }

    /** Returns the port to serve on; stores and reports it only when it had to move. Keeps the stored port when none is free. */
    fun resolve(stored: Int, canBind: (Int) -> Boolean, store: (Int) -> Unit, moved: (from: Int, to: Int) -> Unit): Int {
        if (canBind(stored)) return stored
        val chosen = drawOrNull(avoid = stored, canBind = canBind) ?: return stored
        store(chosen)
        moved(stored, chosen)
        return chosen
    }

    /** The bind failed on [failed] although it looked free: stores the next free port and reports the move. False when none is free. */
    fun relocate(failed: Int, canBind: (Int) -> Boolean, store: (Int) -> Unit, moved: (from: Int, to: Int) -> Unit): Boolean {
        val chosen = drawOrNull(avoid = failed, canBind = canBind) ?: return false
        store(chosen)
        moved(failed, chosen)
        return true
    }

    fun relocateNow(failed: Int): Boolean = relocate(
        failed = failed,
        canBind = { canBind(it, com.fileapex.network.LanInterfaceBinding.shareServerListenHost()) },
        store = ::storeLocalSharePort,
        moved = { from, to ->
            DesktopLifecycleLog.log("share port $from could not be used, moved to $to")
            BriefToast.show(com.fileapex.i18n.AppI18n.t("share_port_moved", from, to))
        }
    )

    /** Called before the share server binds: settles the port on the live network host and tells the user when it moved. */
    fun settle() {
        resolve(
            stored = loadLocalIdentity().sharePort,
            canBind = { canBind(it, com.fileapex.network.LanInterfaceBinding.shareServerListenHost()) },
            store = ::storeLocalSharePort,
            moved = { from, to ->
                DesktopLifecycleLog.log("share port $from is taken, moved to $to")
                BriefToast.show(com.fileapex.i18n.AppI18n.t("share_port_moved", from, to))
            }
        )
    }

    /** A port the user typed: only a free one is stored, and the share server restarts on it. */
    fun apply(requested: Int, current: Int, canBind: (Int) -> Boolean, store: (Int) -> Unit, restart: () -> Unit): SharePortResult {
        if (!isValid(requested)) return SharePortResult.Invalid
        if (requested == current) return SharePortResult.Unchanged
        if (!canBind(requested)) return SharePortResult.Busy
        store(requested)
        restart()
        return SharePortResult.Saved(requested)
    }

    val handler: SharePortControl.Handler = object : SharePortControl.Handler {
        override fun current(): Int = loadLocalIdentity().sharePort

        override fun apply(port: Int): SharePortResult = apply(
            requested = port,
            current = current(),
            canBind = { canBind(it, com.fileapex.network.LanInterfaceBinding.shareServerListenHost()) },
            store = ::storeLocalSharePort,
            restart = {
                ServerLifecycleManager.stop()
                ServerLifecycleManager.ensureRunning()
            }
        )
    }
}
