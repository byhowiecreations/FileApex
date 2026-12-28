package com.fileapex.wear.link

import com.fileapex.platform.BatteryBulletinPolicy
import kotlinx.serialization.Serializable

/** One discharge of the watch, as far as the watch has seen it. */
@Serializable
data class WatchBatteryState(
    val cycle: Long,
    val startedAt: Long,
    val startLevel: Int,
    val lastLevel: Int,
    val alerted: Boolean = false,
    /** The phone was told the watch is low and not yet told otherwise. */
    val standing: Boolean = false
)

data class WatchBatteryStep(val state: WatchBatteryState?, val tell: WatchBattery?, val nextLookMs: Long?)

/**
 * Wear OS does not deliver the battery low signal to an app that is not running, so the watch plans its next look at the
 * battery from its own drain. Each look covers part of what is left, which makes them few while the watch is full.
 */
object WatchBatteryCycle {
    private const val HOUR_MS = 60 * 60 * 1000L
    private const val SHORTEST_MS = 15 * 60 * 1000L
    private const val LONGEST_UNMEASURED_MS = 3 * HOUR_MS
    private const val LONGEST_MS = 6 * HOUR_MS
    private const val ASSUMED_PERCENT_PER_HOUR = 12.0
    /** The drain can rise, for example during a workout. */
    private const val HEADROOM = 1.5
    private const val MEASURABLE_DROP = 2
    /** More than a level reading wobbles by. */
    private const val CHARGED_JUMP = 3

    fun step(before: WatchBatteryState?, level: Int?, charging: Boolean, now: Long): WatchBatteryStep {
        if (level == null) return WatchBatteryStep(before, null, if (charging) null else HOUR_MS)
        val takeBack = before?.takeIf { it.standing }?.let { WatchBattery(false, level, "", it.cycle) }
        if (charging) {
            val stillLow = before?.alerted == true && !BatteryBulletinPolicy.shouldClearAlertedCycle(true, level)
            return WatchBatteryStep(if (stillLow) before.copy(lastLevel = level, standing = false) else null, takeBack, null)
        }
        // A watch that was charged while switched off never saw the charger.
        val chargedUnseen = before != null && level > BatteryBulletinPolicy.LOW_THRESHOLD_PERCENT && level > before.lastLevel + CHARGED_JUMP
        val current = if (before == null || chargedUnseen) WatchBatteryState(now, now, level, level) else before.copy(lastLevel = level)
        if (BatteryBulletinPolicy.shouldPostAlert(level, false, current.alerted)) {
            return WatchBatteryStep(current.copy(alerted = true, standing = true), WatchBattery(true, level, "", current.cycle), null)
        }
        return WatchBatteryStep(current, takeBack.takeIf { chargedUnseen }, if (current.alerted) null else nextLookMs(current, now))
    }

    private fun nextLookMs(state: WatchBatteryState, now: Long): Long {
        val left = state.lastLevel - BatteryBulletinPolicy.LOW_THRESHOLD_PERCENT
        val drop = state.startLevel - state.lastLevel
        val measured = drop >= MEASURABLE_DROP && now > state.startedAt
        val perHour = if (measured) drop * HEADROOM * HOUR_MS / (now - state.startedAt) else ASSUMED_PERCENT_PER_HOUR
        return (left / perHour * HOUR_MS).toLong().coerceIn(SHORTEST_MS, if (measured) LONGEST_MS else LONGEST_UNMEASURED_MS)
    }
}
