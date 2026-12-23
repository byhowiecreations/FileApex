package com.fileapex.platform

import com.fileapex.domain.diagnostics.BatteryDiagnostics

/** The battery as the device reports it; the Mac keeps to the low power flag. */
internal expect fun platformBatteryDiagnostics(lowPowerMode: Boolean): BatteryDiagnostics
