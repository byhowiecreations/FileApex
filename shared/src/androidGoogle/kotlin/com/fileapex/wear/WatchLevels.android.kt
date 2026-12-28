package com.fileapex.wear

import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.domain.diagnostics.WatchBatteryDiagnostics
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WatchLevel
import com.fileapex.wear.link.WearLink
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

/** A phone without Google Play services answers with an error; that is no watch. */
actual suspend fun watchBatteries(): List<WatchBatteryDiagnostics> {
    val context = androidAppContextOrNull() ?: return emptyList()
    val nodes = cancellableCatching("WatchLevels nodes") {
        Wearable.getCapabilityClient(context).getCapability(WearLink.WATCH_CAPABILITY, CapabilityClient.FILTER_REACHABLE).await().nodes
    }.getOrNull().orEmpty()
    if (nodes.isEmpty()) return emptyList()
    val messages = Wearable.getMessageClient(context)
    return WatchLevels.collect(nodes.map { it.id to it.displayName }) { id ->
        WearLink.decode(WatchLevel.serializer(), messages.sendRequest(id, WearLink.LEVEL, ByteArray(0)).await())
    }
}
