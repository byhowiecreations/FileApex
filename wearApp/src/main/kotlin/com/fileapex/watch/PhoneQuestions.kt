package com.fileapex.watch

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.fileapex.wear.link.WatchLevel
import com.fileapex.wear.link.WearLink
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.WearableListenerService

/** Null for a question this version does not know. */
internal fun answerPhone(path: String, level: () -> WatchLevel): ByteArray? =
    if (path == WearLink.LEVEL) WearLink.encode(WatchLevel.serializer(), level()) else null

/** Started by Google Play services when someone checks the batteries, and gone again afterwards. */
class PhoneQuestionsService : WearableListenerService() {
    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? =
        answerPhone(path) { currentLevel(this) }?.let { Tasks.forResult(it) }
}

internal fun currentLevel(context: Context): WatchLevel {
    val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val raw = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    return WatchLevel(
        name = watchName(context),
        levelPercent = if (raw < 0 || scale <= 0) null else raw * 100 / scale,
        charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
        lowPower = context.getSystemService(PowerManager::class.java).isPowerSaveMode
    )
}
