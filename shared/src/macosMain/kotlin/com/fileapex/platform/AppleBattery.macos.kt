package com.fileapex.platform

import com.fileapex.domain.diagnostics.BatteryDiagnostics

internal actual fun platformBatteryDiagnostics(lowPowerMode: Boolean): BatteryDiagnostics = BatteryDiagnostics(lowPowerMode = lowPowerMode)
