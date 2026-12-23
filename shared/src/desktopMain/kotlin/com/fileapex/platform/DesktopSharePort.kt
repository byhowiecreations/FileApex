package com.fileapex.platform

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.identity.storeLocalSharePort
import com.fileapex.i18n.AppI18n
import com.fileapex.network.LanInterfaceBinding
import com.fileapex.network.ServerLifecycleManager

/** The port this desktop serves on: kept in the identity file, redrawn at random when the stored port is taken. */
object DesktopSharePort {
    fun relocateNow(failed: Int): Boolean = SharePortSelection.relocate(
        failed = failed,
        canBind = { SharePortSelection.canBind(it, LanInterfaceBinding.shareServerListenHost()) },
        store = ::storeLocalSharePort,
        moved = { from, to ->
            DesktopLifecycleLog.log("share port $from could not be used, moved to $to")
            BriefToast.show(AppI18n.t("share_port_moved", from, to))
        }
    )

    /** Called before the share server binds: settles the port on the live network host and tells the user when it moved. */
    fun settle() {
        SharePortSelection.resolve(
            stored = loadLocalIdentity().sharePort,
            canBind = { SharePortSelection.canBind(it, LanInterfaceBinding.shareServerListenHost()) },
            store = ::storeLocalSharePort,
            moved = { from, to ->
                DesktopLifecycleLog.log("share port $from is taken, moved to $to")
                BriefToast.show(AppI18n.t("share_port_moved", from, to))
            }
        )
    }

    /** A port the user typed: only a free one is stored, and the share server restarts on it. */
    fun apply(requested: Int, current: Int, canBind: (Int) -> Boolean, store: (Int) -> Unit, restart: () -> Unit): SharePortResult {
        if (!SharePortSelection.isValid(requested)) return SharePortResult.Invalid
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
            canBind = { SharePortSelection.canBind(it, LanInterfaceBinding.shareServerListenHost()) },
            store = ::storeLocalSharePort,
            restart = {
                ServerLifecycleManager.stop()
                ServerLifecycleManager.ensureRunning()
            }
        )
    }
}
