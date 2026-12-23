package com.fileapex.platform

import com.fileapex.domain.diagnostics.ThermalDiagnostics
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.thermalState

internal fun thermalLabel(state: NSProcessInfoThermalState): String = when (state) {
    NSProcessInfoThermalState.NSProcessInfoThermalStateNominal -> "Nominal"
    NSProcessInfoThermalState.NSProcessInfoThermalStateFair -> "Fair"
    NSProcessInfoThermalState.NSProcessInfoThermalStateSerious -> "Serious"
    NSProcessInfoThermalState.NSProcessInfoThermalStateCritical -> "Critical"
    else -> "Unknown"
}

/** Apple exposes a pressure level only, never a temperature. */
internal fun platformThermalDiagnostics() = ThermalDiagnostics(state = thermalLabel(NSProcessInfo.processInfo.thermalState))
