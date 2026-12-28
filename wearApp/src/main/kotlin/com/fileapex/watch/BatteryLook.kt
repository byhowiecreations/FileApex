package com.fileapex.watch

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.fileapex.wear.link.WatchBattery
import com.fileapex.wear.link.WatchBatteryCycle
import com.fileapex.wear.link.WatchBatteryState
import com.fileapex.wear.link.WearLink
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** One look at the battery: tells the phone when the watch became low or was charged, and plans the next look. */
object BatteryLook {
    private const val TAG = "BatteryLook"
    private const val PREFS = "battery_look"
    private const val KEY_STATE = "state"
    private const val JOB_ID = 1
    private const val RETRY_MS = 15 * 60 * 1000L
    private val mutex = Mutex()

    /** [beforePlan] lets a running job end first: planning under the same number would stop it halfway. */
    suspend fun take(context: Context, beforePlan: () -> Unit = {}) = mutex.withLock {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = WearLink.decode(WatchBatteryState.serializer(), prefs.getString(KEY_STATE, null)?.encodeToByteArray())
        val now = currentLevel(app)

        val step = WatchBatteryCycle.step(before, now.levelPercent, now.charging, System.currentTimeMillis())
        if (step.tell != null && !tell(app, step.tell)) {
            // The old state stays, so the next look says it again.
            beforePlan()
            plan(app, RETRY_MS)
            return@withLock
        }
        prefs.edit().putString(KEY_STATE, step.state?.let { WearLink.encode(WatchBatteryState.serializer(), it).decodeToString() }).apply()
        beforePlan()
        plan(app, step.nextLookMs)
    }

    /** Google Play services keeps the latest state and hands it over when the phone is back in reach. */
    private suspend fun tell(context: Context, battery: WatchBattery): Boolean = try {
        val request = PutDataRequest.create(WearLink.BATTERY)
            .setData(WearLink.encode(WatchBattery.serializer(), battery.copy(name = watchName(context))))
            .setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
        true
    } catch (error: ApiException) {
        Log.w(TAG, "could not tell the phone: ${error.statusCode}")
        false
    }

    private fun plan(context: Context, waitMs: Long?) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (waitMs == null) {
            scheduler.cancel(JOB_ID)
            return
        }
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, BatteryLookService::class.java))
                .setMinimumLatency(waitMs)
                .setPersisted(true)
                .build()
        )
    }
}

private val lookScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class BatteryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action !in ACTIONS) return
        val pending = goAsync()
        lookScope.launch {
            try {
                BatteryLook.take(context)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED,
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}

class BatteryLookService : JobService() {
    private var look: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        look = lookScope.launch { BatteryLook.take(this@BatteryLookService) { jobFinished(params, false) } }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        look?.cancel()
        return true
    }
}
