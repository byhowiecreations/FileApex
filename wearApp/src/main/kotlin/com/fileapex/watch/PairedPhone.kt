package com.fileapex.watch

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.fileapex.wear.link.WearLink
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** The phone that runs FileApex, over the Wear OS Data Layer. */
class PairedPhone(context: Context) : Phone {
    private val appContext = context.applicationContext

    override suspend fun ask(path: String, body: ByteArray): ByteArray? = try {
        withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
            val phones = Wearable.getCapabilityClient(appContext)
                .getCapability(WearLink.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE).await().nodes
            val phone = phones.firstOrNull { it.isNearby } ?: phones.firstOrNull() ?: return@withTimeoutOrNull null
            Wearable.getMessageClient(appContext).sendRequest(phone.id, path, body).await()
        }
    } catch (error: ApiException) {
        Log.w("PairedPhone", "$path failed: ${error.statusCode}")
        null
    }

    private companion object {
        /** The phone may have to start FileApex first. */
        const val ANSWER_TIMEOUT_MS = 15_000L
    }
}

/** The name the owner gave the watch. */
internal fun watchName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME).orEmpty().ifBlank { Build.MODEL }
