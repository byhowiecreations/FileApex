@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.domain.diagnostics.BatteryDiagnostics
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryState
import kotlin.math.roundToInt

internal fun chargingLabel(state: UIDeviceBatteryState): String = when (state) {
    UIDeviceBatteryState.UIDeviceBatteryStateUnplugged -> "Discharging"
    UIDeviceBatteryState.UIDeviceBatteryStateCharging -> "Charging"
    UIDeviceBatteryState.UIDeviceBatteryStateFull -> "Full"
    else -> "Unknown"
}

/** UIKit reports -1 when the level is unknown, as on the simulator before monitoring is on. */
internal fun levelPercentOf(level: Float): Int? = if (level < 0f) null else (level * 100f).roundToInt()

internal actual fun platformBatteryDiagnostics(lowPowerMode: Boolean): BatteryDiagnostics {
    val device = UIDevice.currentDevice
    device.batteryMonitoringEnabled = true
    return BatteryDiagnostics(
        levelPercent = levelPercentOf(device.batteryLevel),
        chargingState = chargingLabel(device.batteryState),
        lowPowerMode = lowPowerMode
    )
}
