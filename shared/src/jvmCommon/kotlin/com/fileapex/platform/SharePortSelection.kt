package com.fileapex.platform

import com.fileapex.data.identity.LocalIdentity
import com.fileapex.network.LanInterfaceBinding
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket

/** Shared share-port validation, probing, and fallback selection used by desktop and Android. */
object SharePortSelection {
    private const val MIN_PORT = 1024
    private const val MAX_PORT = 65534

    /** Below OS ephemeral ranges (Linux from 32768, Windows/macOS from 49152) and away from common defaults. */
    val RANDOM_RANGE = 20_000..31_999
    private const val DRAW_ATTEMPTS = 50

    /** A random free port with a free neighbour (the TLS front's first choice); null when 50 draws found none. */
    fun drawOrNull(
        avoid: Int? = null,
        canBind: (Int) -> Boolean = { canBind(it, LanInterfaceBinding.shareServerListenHost()) }
    ): Int? {
        repeat(DRAW_ATTEMPTS) {
            val candidate = RANDOM_RANGE.random()
            if (candidate != avoid && canBind(candidate) && canBind(candidate + 1)) return candidate
        }
        return null
    }

    fun randomPort(
        canBind: (Int) -> Boolean = { canBind(it, LanInterfaceBinding.shareServerListenHost()) }
    ): Int = drawOrNull(canBind = canBind) ?: LocalIdentity.DEFAULT_SHARE_PORT

    fun firstPortOrNull(storedPort: String?, draw: () -> Int): Int? =
        if (storedPort.isNullOrBlank()) draw() else null

    fun isValid(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    fun parse(raw: String?): Int =
        raw?.trim()?.toIntOrNull()?.takeIf(::isValid) ?: LocalIdentity.DEFAULT_SHARE_PORT

    fun canBind(port: Int, host: String): Boolean =
        try {
            ServerSocket().use { socket ->
                socket.bind(InetSocketAddress(host, port))
            }
            true
        } catch (_: IOException) {
            false
        }

    /** Returns the port to serve on; stores and reports it only when it had to move. Keeps the stored port when none is free. */
    fun resolve(
        stored: Int,
        canBind: (Int) -> Boolean,
        store: (Int) -> Unit,
        moved: (from: Int, to: Int) -> Unit
    ): Int {
        if (canBind(stored)) return stored
        val chosen = drawOrNull(avoid = stored, canBind = canBind) ?: return stored
        store(chosen)
        moved(stored, chosen)
        return chosen
    }

    /** The bind failed on [failed] although it looked free: stores the next free port and reports the move. False when none is free. */
    fun relocate(
        failed: Int,
        canBind: (Int) -> Boolean,
        store: (Int) -> Unit,
        moved: (from: Int, to: Int) -> Unit
    ): Boolean {
        val chosen = drawOrNull(avoid = failed, canBind = canBind) ?: return false
        store(chosen)
        moved(failed, chosen)
        return true
    }
}
