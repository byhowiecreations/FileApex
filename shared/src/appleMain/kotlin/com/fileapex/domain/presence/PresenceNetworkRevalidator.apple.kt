@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.domain.presence

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.util.NetworkUtils
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.darwin.dispatch_queue_create

/** Fires [onTransition] when the set of LAN addresses differs from the last one seen; path reports that change nothing are ignored. */
internal class AppleLanTransitionMonitor(private val snapshot: () -> Set<String>, private val onTransition: () -> Unit) {
    private val lock = Lock()
    private var last = snapshot()

    fun onPathUpdate() {
        val next = snapshot()
        val changed = lock.withLock { (next != last).also { if (it) last = next } }
        if (changed) onTransition()
    }
}

private object AppleLanNetworkTransitionMonitor {
    @Volatile
    private var started = false
    private val lock = Lock()

    fun ensureRegistered() {
        if (!lock.withLock { (!started).also { started = true } }) return
        val monitor = AppleLanTransitionMonitor(snapshot = { NetworkUtils.lanBindCandidates().toSet() }) {
            println("AppleLanNetworkTransitionMonitor: LAN interfaces changed - revalidating")
            PresenceNetworkRevalidator.onLanNetworkTransition()
        }
        val path = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(path) { _ -> monitor.onPathUpdate() }
        nw_path_monitor_set_queue(path, dispatch_queue_create("com.fileapex.lan-path", null))
        nw_path_monitor_start(path)
    }
}

actual fun registerLanNetworkTransitionListener() = AppleLanNetworkTransitionMonitor.ensureRegistered()
