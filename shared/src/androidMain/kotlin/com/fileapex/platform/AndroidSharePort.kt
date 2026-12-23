package com.fileapex.platform

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.identity.storeLocalSharePort
import com.fileapex.network.LanInterfaceBinding
import com.fileapex.platform.log.Log

/** Relocates Android's share port off a taken port so the share server still starts without crashing or staying down. */
object AndroidSharePort {
    private const val TAG = "AndroidSharePort"

    fun settle() {
        SharePortSelection.resolve(
            stored = loadLocalIdentity().sharePort,
            canBind = { SharePortSelection.canBind(it, LanInterfaceBinding.shareServerListenHost()) },
            store = ::storeLocalSharePort,
            moved = { from, to ->
                Log.w(TAG, "share port $from is taken, moved to $to")
            }
        )
    }

    fun relocateNow(failed: Int): Boolean = SharePortSelection.relocate(
        failed = failed,
        canBind = { SharePortSelection.canBind(it, LanInterfaceBinding.shareServerListenHost()) },
        store = ::storeLocalSharePort,
        moved = { from, to ->
            Log.w(TAG, "share port $from could not be used, moved to $to")
        }
    )
}
