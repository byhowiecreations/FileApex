package com.fileapex.wear

import com.fileapex.domain.diagnostics.WatchBatteryDiagnostics

actual suspend fun watchBatteries(): List<WatchBatteryDiagnostics> = emptyList()
