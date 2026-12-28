package com.fileapex.wear

import android.content.Intent
import android.net.Uri
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WearLink
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private data class Watches(val without: List<Node>, val withApp: Int)

/** A phone without Google Play services or without a watch answers with an error; that is no watch. */
private suspend fun watches(): Watches? {
    val context = androidAppContextOrNull() ?: return null
    return cancellableCatching("WatchAppInstall watches") {
        val connected = Wearable.getNodeClient(context).connectedNodes.await()
        if (connected.isEmpty()) return null
        val ready = Wearable.getCapabilityClient(context)
            .getCapability(WearLink.WATCH_CAPABILITY, CapabilityClient.FILTER_ALL).await().nodes.map { it.id }.toSet()
        Watches(connected.filter { it.id !in ready }, ready.size)
    }.getOrNull()
}

actual suspend fun watchAppState(): WatchAppState = withContext(Dispatchers.IO) {
    val found = watches()
    when {
        found == null -> WatchAppState.NoWatch
        found.without.isNotEmpty() -> WatchAppState.Missing
        else -> WatchAppState.Installed
    }
}

actual suspend fun openWatchAppInstall(): Boolean = withContext(Dispatchers.IO) {
    val context = androidAppContextOrNull() ?: return@withContext false
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).addCategory(Intent.CATEGORY_BROWSABLE)
    val direct = Executor { it.run() }
    val helper = RemoteActivityHelper(context, direct)
    watches()?.without.orEmpty().count { node ->
        cancellableCatching("WatchAppInstall open") {
            val opening = helper.startRemoteActivity(page, node.id)
            suspendCancellableCoroutine { done ->
                opening.addListener({ done.resume(Unit) }, direct)
                done.invokeOnCancellation { opening.cancel(true) }
            }
            opening.get()
        }.isSuccess
    } > 0
}
