package com.fileapex.wear

import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.WatchBatteryDiagnostics
import com.fileapex.platform.collectFastBatteryDiagnostics
import com.fileapex.util.cancellableCatching
import com.fileapex.wear.link.WatchLevel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** The levels of the watches connected to this phone; empty where there are none. */
expect suspend fun watchBatteries(): List<WatchBatteryDiagnostics>

/** This device's battery together with those of its watches. */
suspend fun batteryWithWatches(): BatteryDiagnostics = collectFastBatteryDiagnostics().copy(watches = watchBatteries())

object WatchLevels {
    /** Short enough that the phone's own level still arrives in time everywhere. */
    private const val ANSWER_TIMEOUT_MS = 4_000L

    /** [watches] are ids with a name to use until the watch gives its own. All are asked at once. */
    suspend fun collect(
        watches: List<Pair<String, String>>,
        timeoutMs: Long = ANSWER_TIMEOUT_MS,
        ask: suspend (String) -> WatchLevel?
    ): List<WatchBatteryDiagnostics> = coroutineScope {
        watches.map { (id, name) ->
            async {
                val answer = withTimeoutOrNull(timeoutMs) { cancellableCatching("WatchLevels collect") { ask(id) }.getOrNull() }
                WatchBatteryDiagnostics(
                    name = WatchNames.clean(answer?.name.orEmpty().ifBlank { name }),
                    levelPercent = answer?.levelPercent?.takeIf { it in 0..100 },
                    chargingState = when (answer?.charging) {
                        null -> ""
                        true -> "Charging"
                        false -> "Discharging"
                    },
                    lowPowerMode = answer?.lowPower == true
                )
            }
        }.awaitAll()
    }
}
