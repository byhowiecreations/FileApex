package com.fileapex.presentation.devices

import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.presentation.BatteryStatusItem
import com.fileapex.wear.WatchNames

private const val MAX_WATCHES = 8

/** The watches a device reported with its battery, each as its own entry of the list. */
fun watchBatteryItems(ownerId: String, battery: BatteryDiagnostics?): List<BatteryStatusItem> =
    battery?.watches.orEmpty().take(MAX_WATCHES).mapIndexed { index, watch ->
        BatteryStatusItem(
            deviceId = "$ownerId/watch/$index",
            deviceName = WatchNames.clean(watch.name),
            levelPercent = watch.levelPercent?.takeIf { it in 0..100 },
            chargingState = watch.chargingState.take(MAX_STATE_CHARS),
            lowPowerMode = watch.lowPowerMode,
            online = true
        )
    }

private const val MAX_STATE_CHARS = 20

internal fun watchBatteryLine(item: BatteryStatusItem, nameColumnWidth: Int): String {
    val percent = item.levelPercent?.let { "$it%" } ?: "---"
    val state = if (item.levelPercent == null) "TIMEOUT" else item.chargingState.uppercase()
    val lowPower = if (item.lowPowerMode) " [LOW POWER]" else ""
    return "[ONLINE]  ${item.deviceName.padEnd(nameColumnWidth)}│ ${percent.padStart(4)} │ [$state]$lowPower"
}
