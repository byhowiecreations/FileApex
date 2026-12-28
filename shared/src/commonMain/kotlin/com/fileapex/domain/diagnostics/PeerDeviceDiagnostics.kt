package com.fileapex.domain.diagnostics

import kotlinx.serialization.Serializable

/**
 * On-demand peer diagnostic snapshot, never included in periodic LAN heartbeats.
 */
@Serializable
data class PeerDeviceDiagnostics(
    val collectedAtEpochMs: Long,
    val platform: String = "",
    val device: DeviceIdentityDiagnostics = DeviceIdentityDiagnostics(),
    val processor: ProcessorDiagnostics = ProcessorDiagnostics(),
    val display: DisplayDiagnostics = DisplayDiagnostics(),
    val battery: BatteryDiagnostics = BatteryDiagnostics(),
    val storage: StorageDiagnostics = StorageDiagnostics(),
    val network: NetworkDiagnostics = NetworkDiagnostics(),
    val uptime: UptimeDiagnostics = UptimeDiagnostics(),
    val thermal: ThermalDiagnostics = ThermalDiagnostics(),
    val memory: MemoryDiagnostics = MemoryDiagnostics(),
    /** The app on that device. Empty from a device too old to report it, so a viewer never shows its own version for it. */
    val app: AppDiagnostics = AppDiagnostics()
)

@Serializable
data class AppDiagnostics(
    val versionName: String = "",
    val versionCode: Int = 0,
    /** Where the install came from: `github`, `fdroid`, `play`, `docker` or `appstore`. */
    val source: String = ""
)

@Serializable
data class DeviceIdentityDiagnostics(
    val make: String = "",
    val model: String = "",
    val kernelVersion: String = "",
    val osBuildVersion: String = ""
)

@Serializable
data class ProcessorDiagnostics(
    val architecture: String = "",
    val hardware: String = "",
    val activeCoreCount: Int? = null,
    val totalCoreCount: Int? = null,
    val frequencyScaling: String = ""
)

@Serializable
data class DisplayDiagnostics(
    val resolution: String = "",
    val refreshRateHz: Float? = null,
    val brightnessPercent: Int? = null,
    /** Graphics cards; empty from a device or platform that does not report them yet. */
    val gpus: List<GpuDiagnostics> = emptyList()
)

@Serializable
data class GpuDiagnostics(
    val name: String = "",
    /** Dedicated video memory, or null when the driver does not say. */
    val memoryBytes: Long? = null
)

@Serializable
data class BatteryDiagnostics(
    val levelPercent: Int? = null,
    /** AC, USB, Wireless, Discharging, Full, Not available, Unknown */
    val chargingState: String = "",
    val temperatureCelsius: Double? = null,
    val lowPowerMode: Boolean = false,
    /** The watches connected to this phone. Only a battery check asks them. */
    val watches: List<WatchBatteryDiagnostics> = emptyList()
)

@Serializable
data class WatchBatteryDiagnostics(
    val name: String,
    /** Null for a watch that did not answer. */
    val levelPercent: Int? = null,
    val chargingState: String = "",
    val lowPowerMode: Boolean = false
)

@Serializable
data class StorageDiagnostics(
    val usedBytes: Long? = null,
    val totalBytes: Long? = null
)

@Serializable
data class NetworkDiagnostics(
    /** Wi-Fi, Ethernet, Cellular, Unknown */
    val interfaceType: String = "",
    val ssid: String = "",
    val signalDbm: Int? = null,
    val linkSpeedMbps: Int? = null,
    /** 2.4 GHz, 5 GHz, 6 GHz, Unknown */
    val frequencyBand: String = "",
    val channel: Int? = null,
    /** LTE, 5G NR, HSPA, etc., populated when [interfaceType] is Cellular. */
    val networkGeneration: String = "",
    val carrier: String = "",
    /** Downlink/uplink frequency in MHz when available on cellular. */
    val frequencyMhz: Int? = null,
    val cellBand: String = ""
)

@Serializable
data class UptimeDiagnostics(
    val uptimeMs: Long? = null,
    val bootEpochMs: Long? = null
)

@Serializable
data class ThermalDiagnostics(
    /** Nominal, Fair, Serious, Critical, Unknown, Not available */
    val state: String = "",
    val temperatureCelsius: Double? = null
)

@Serializable
data class MemoryDiagnostics(
    val totalBytes: Long? = null,
    val availableBytes: Long? = null,
    val usedBytes: Long? = null
)
