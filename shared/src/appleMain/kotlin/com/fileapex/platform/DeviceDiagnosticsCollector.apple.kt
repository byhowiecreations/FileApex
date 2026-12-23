package com.fileapex.platform

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.DeviceIdentityDiagnostics
import com.fileapex.domain.diagnostics.DiagnosticGroup
import com.fileapex.domain.diagnostics.MemoryDiagnostics
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.diagnostics.ProcessorDiagnostics

actual fun collectPlatformDeviceDiagnostics(groups: Set<DiagnosticGroup>?): PeerDeviceDiagnostics {
    val summary = collectPlatformDeviceSummary()
    val totalMemory = AppleDeviceInfo.physicalMemoryBytes()
    val available = AppleDeviceInfo.availableMemoryBytes()
    return summary.copy(
        memory = MemoryDiagnostics(totalBytes = totalMemory, availableBytes = available, usedBytes = available?.let { totalMemory - it })
    )
}

actual fun collectPlatformDeviceSummary(): PeerDeviceDiagnostics = PeerDeviceDiagnostics(
    collectedAtEpochMs = currentTimeMillis(),
    platform = currentPlatformLabel(),
    device = DeviceIdentityDiagnostics(
        make = "Apple",
        model = AppleDeviceInfo.model,
        kernelVersion = AppleDeviceInfo.kernelVersion,
        osBuildVersion = AppleDeviceInfo.osVersion
    ),
    processor = ProcessorDiagnostics(
        architecture = AppleDeviceInfo.architecture,
        activeCoreCount = AppleDeviceInfo.activeCores,
        totalCoreCount = AppleDeviceInfo.totalCores
    ),
    battery = collectFastBatteryDiagnostics(),
    thermal = platformThermalDiagnostics(),
    display = platformDisplayDiagnostics(),
    memory = MemoryDiagnostics(totalBytes = AppleDeviceInfo.physicalMemoryBytes()),
    app = collectAppDiagnostics()
)

actual fun collectFastBatteryDiagnostics(): BatteryDiagnostics = platformBatteryDiagnostics(isTransferLowPowerMode())
