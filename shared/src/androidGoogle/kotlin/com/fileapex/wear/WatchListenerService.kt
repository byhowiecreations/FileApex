package com.fileapex.wear

import com.fileapex.platform.FileApexAndroidBootstrap
import com.fileapex.platform.log.Log
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WatchBattery
import com.fileapex.wear.link.WearLink
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.asTask
import kotlinx.coroutines.withTimeoutOrNull

/** Started by Google Play services when the paired watch asks something, and gone again afterwards. */
class WatchListenerService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (!path.startsWith(PREFIX)) return null
        return scope.async {
            check(FileApexAndroidBootstrap.ensureInitialized(applicationContext)) { "storage is locked" }
            checkNotNull(WatchRequests(LiveWatchBoard(applicationContext)).answer(path, request)) { "unknown request" }
        }.asTask()
    }

    /** Runs on this service's own background thread, and Google Play services lets go of the process when it returns. */
    override fun onDataChanged(events: DataEventBuffer) {
        val states = events.filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WearLink.BATTERY }
            .mapNotNull { event ->
                val watch = event.dataItem.uri.host ?: return@mapNotNull null
                WearLink.decode(WatchBattery.serializer(), event.dataItem.data)?.let { watch to it }
            }
        if (states.isEmpty()) return
        cancellableCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(APPLY_TIMEOUT_MS) {
                    check(FileApexAndroidBootstrap.ensureInitialized(applicationContext)) { "storage is locked" }
                    states.forEach { (watch, battery) -> LiveWatchBoard.battery.apply(watch, battery) }
                } ?: Log.w(TAG, "watch battery state timed out")
            }
        }.onFailure { Log.w(TAG, "watch battery state failed: ${it.message}") }
    }

    private companion object {
        const val TAG = "WatchListener"
        const val PREFIX = "/fileapex/"
        const val APPLY_TIMEOUT_MS = 20_000L
    }
}
