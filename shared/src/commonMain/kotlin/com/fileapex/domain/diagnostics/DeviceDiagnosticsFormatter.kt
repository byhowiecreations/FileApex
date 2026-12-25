package com.fileapex.domain.diagnostics

import kotlin.math.roundToLong
import com.fileapex.platform.formatDecimal
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.formatLocalizedNumber
import com.fileapex.util.TimeUtils

/** Human-readable labels for [PeerDeviceDiagnostics] UI rows. */
object DeviceDiagnosticsFormatter {
    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return "-"
        return com.fileapex.platform.formatHostFileSize(bytes)
    }

    fun formatPercent(value: Int?): String =
        value?.takeIf { it in 0..100 }?.let { "$it%" } ?: "-"

    fun formatTemperature(celsius: Double?): String =
        celsius?.let { formatDecimal(it, 1) + " °C" } ?: "-"

    fun formatDbm(value: Int?): String =
        value?.let { "$it dBm" } ?: "-"

    fun formatFrequencyMhz(value: Int?): String =
        value?.takeIf { it > 0 }?.let { "$it MHz" } ?: "-"

    fun formatUptime(uptimeMs: Long?): String {
        if (uptimeMs == null || uptimeMs < 0L) return "-"
        val totalMinutes = uptimeMs / 60_000L
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return buildList {
            if (days > 0) add(AppI18n.t("diag_uptime_d", days.toString()))
            if (hours > 0) add(AppI18n.t("diag_uptime_h", hours.toString()))
            add(AppI18n.t("diag_uptime_m", minutes.toString()))
        }.joinToString(" ")
    }

    fun formatBootEpoch(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "-"
        return TimeUtils.formatUtcToLocal(epochMs)
    }

    fun storageSummary(storage: StorageDiagnostics): String {
        val used = storage.usedBytes
        val total = storage.totalBytes
        if (used == null || total == null || total <= 0L) {
            return "-"
        }
        return AppI18n.t("storage_used", formatBytes(used), formatBytes(total))
    }

    fun memorySummary(memory: MemoryDiagnostics): String {
        val available = memory.availableBytes
        val total = memory.totalBytes
        if (available == null || total == null || total <= 0L) {
            return "-"
        }
        val used = memory.usedBytes ?: (total - available).coerceAtLeast(0L)
        return AppI18n.t(
            "memory_free_of",
            formatBytes(available),
            formatBytes(total),
            formatBytes(used)
        )
    }

    /** One line per card, with its memory in whole gigabytes (megabytes under 1 GB), the way Windows names it. */
    fun graphicsSummary(gpus: List<GpuDiagnostics>): String {
        if (gpus.isEmpty()) return "-"
        return gpus.joinToString("\n") { gpu ->
            val memory = gpu.memoryBytes?.takeIf { it > 0 }?.let { bytes ->
                val gib = bytes / (1024.0 * 1024.0 * 1024.0)
                if (gib >= 1.0) "${gib.roundToLong()} GB" else "${(bytes / (1024.0 * 1024.0)).roundToLong()} MB"
            }
            if (memory == null) gpu.name else "${gpu.name} ($memory)"
        }
    }

    fun formatRefreshRate(hz: Float?): String =
        hz?.takeIf { it > 0f }?.let { formatDecimal(it.toDouble(), 1) + " Hz" } ?: "-"

    fun processorSummary(processor: ProcessorDiagnostics): String {
        val cores = when {
            processor.activeCoreCount != null && processor.totalCoreCount != null ->
                AppI18n.t(
                    "cores_active_total",
                    formatLocalizedNumber(processor.activeCoreCount),
                    formatLocalizedNumber(processor.totalCoreCount)
                )
            processor.totalCoreCount != null ->
                AppI18n.plural("n_cores", processor.totalCoreCount, formatLocalizedNumber(processor.totalCoreCount))
            else -> "-"
        }
        val arch = processor.architecture.ifBlank { "-" }
        val hardware = processor.hardware.ifBlank { "-" }
        val freq = processor.frequencyScaling.ifBlank { "-" }
        return "$arch · $hardware · $cores · $freq"
    }

    /** "0.19.2 (GitHub, build 210)" or "0.19.6a (Docker, build 214)", or a dash from a device too old to report its app version. */
    fun appVersionSummary(app: AppDiagnostics): String {
        if (app.versionName.isBlank()) return "-"
        val source = when (app.source) {
            "play" -> AppI18n.t("app_source_play")
            "fdroid" -> AppI18n.t("app_source_fdroid")
            "github" -> AppI18n.t("app_source_github")
            "docker" -> "Docker"
            "appstore" -> "App Store"
            else -> ""
        }
        val build = if (app.versionCode > 0) AppI18n.t("app_build_number", app.versionCode.toString()) else ""
        val detail = listOf(source, build).filter { it.isNotBlank() }.joinToString(", ")
        return if (detail.isBlank()) app.versionName else "${app.versionName} ($detail)"
    }

    fun detailRows(
        snapshot: PeerDeviceDiagnostics,
        preferences: DeviceDetailsDisplayPreferences = DeviceDetailsDisplayPreferences.defaults()
    ): List<Pair<String, String>> = detailFieldRows(snapshot, preferences).map { it.label to it.value }

    fun detailFieldRows(
        snapshot: PeerDeviceDiagnostics,
        preferences: DeviceDetailsDisplayPreferences = DeviceDetailsDisplayPreferences.defaults()
    ): List<DeviceDetailRow> {
        val networkType = snapshot.network.interfaceType.trim()
        val isWifi = networkType.equals("Wi-Fi", ignoreCase = true)
        val isCellular = networkType.equals("Cellular", ignoreCase = true)

        fun valueFor(field: DeviceDetailsFieldId): String = when (field) {
            DeviceDetailsFieldId.Platform -> snapshot.platform.ifBlank { "-" }
            DeviceDetailsFieldId.Collected -> formatBootEpoch(snapshot.collectedAtEpochMs)
            DeviceDetailsFieldId.Make -> snapshot.device.make.ifBlank { "-" }
            DeviceDetailsFieldId.Model -> snapshot.device.model.ifBlank { "-" }
            DeviceDetailsFieldId.AppVersion -> appVersionSummary(snapshot.app)
            DeviceDetailsFieldId.KeyExchange -> PeerKeyExchange.summary(snapshot.app, snapshot.platform, snapshot.device.osBuildVersion)
            DeviceDetailsFieldId.Kernel -> snapshot.device.kernelVersion.ifBlank { "-" }
            DeviceDetailsFieldId.OsBuild -> snapshot.device.osBuildVersion.ifBlank { "-" }
            DeviceDetailsFieldId.Processor -> processorSummary(snapshot.processor)
            DeviceDetailsFieldId.CpuArchitecture -> snapshot.processor.architecture.ifBlank { "-" }
            DeviceDetailsFieldId.CpuHardware -> snapshot.processor.hardware.ifBlank { "-" }
            DeviceDetailsFieldId.CpuCores -> when {
                snapshot.processor.activeCoreCount != null &&
                    snapshot.processor.totalCoreCount != null ->
                    AppI18n.t(
                        "cores_active_total",
                        formatLocalizedNumber(snapshot.processor.activeCoreCount),
                        formatLocalizedNumber(snapshot.processor.totalCoreCount)
                    )
                snapshot.processor.totalCoreCount != null ->
                    AppI18n.t("n_total", formatLocalizedNumber(snapshot.processor.totalCoreCount))
                else -> "-"
            }
            DeviceDetailsFieldId.CpuFrequency -> snapshot.processor.frequencyScaling.ifBlank { "-" }
            DeviceDetailsFieldId.DisplayResolution -> snapshot.display.resolution.ifBlank { "-" }
            DeviceDetailsFieldId.Graphics -> graphicsSummary(snapshot.display.gpus)
            DeviceDetailsFieldId.RefreshRate -> formatRefreshRate(snapshot.display.refreshRateHz)
            DeviceDetailsFieldId.Brightness -> formatPercent(snapshot.display.brightnessPercent)
            DeviceDetailsFieldId.BatteryLevel -> formatPercent(snapshot.battery.levelPercent)
            DeviceDetailsFieldId.Charging -> localizeCharging(snapshot.battery.chargingState)
            DeviceDetailsFieldId.BatteryTemp -> formatTemperature(snapshot.battery.temperatureCelsius)
            DeviceDetailsFieldId.Storage -> storageSummary(snapshot.storage)
            DeviceDetailsFieldId.NetworkType -> localizeNetworkType(networkType)
            DeviceDetailsFieldId.Ssid -> snapshot.network.ssid.ifBlank { "-" }
            DeviceDetailsFieldId.Signal -> formatDbm(snapshot.network.signalDbm)
            DeviceDetailsFieldId.LinkSpeed ->
                snapshot.network.linkSpeedMbps?.let { "$it Mbps" } ?: "-"
            DeviceDetailsFieldId.FrequencyBand -> snapshot.network.frequencyBand.ifBlank { "-" }
            DeviceDetailsFieldId.Channel -> snapshot.network.channel?.toString() ?: "-"
            DeviceDetailsFieldId.CellularGeneration ->
                snapshot.network.networkGeneration.ifBlank { "-" }
            DeviceDetailsFieldId.CellularCarrier -> snapshot.network.carrier.ifBlank { "-" }
            DeviceDetailsFieldId.CellularSignal -> formatDbm(snapshot.network.signalDbm)
            DeviceDetailsFieldId.CellularFrequency -> formatFrequencyMhz(snapshot.network.frequencyMhz)
            DeviceDetailsFieldId.CellularBand -> snapshot.network.cellBand.ifBlank { "-" }
            DeviceDetailsFieldId.Uptime -> formatUptime(snapshot.uptime.uptimeMs)
            DeviceDetailsFieldId.LastBoot -> formatBootEpoch(snapshot.uptime.bootEpochMs)
            DeviceDetailsFieldId.ThermalState -> localizeThermal(snapshot.thermal.state)
            DeviceDetailsFieldId.ThermalTemp -> formatTemperature(snapshot.thermal.temperatureCelsius)
            DeviceDetailsFieldId.Memory -> memorySummary(snapshot.memory)
        }

        return preferences.visibleFieldIds()
            .filter { field ->
                if (com.fileapex.di.FileApexServices.isPlayStoreBuild && field.cellularOnly) return@filter false
                if (field.wifiOnly && DiagnosticsPlatform.family(snapshot.platform) == MAC_PLATFORM) return@filter false
                if (field == DeviceDetailsFieldId.Graphics && !com.fileapex.platform.PlatformFeatures.reportsGraphics(snapshot.platform)) return@filter false
                if (field in STORAGE_AND_UPTIME && !com.fileapex.platform.PlatformFeatures.reportsStorageAndUptime(snapshot.platform)) return@filter false
                when {
                    field.wifiOnly -> isWifi
                    field.cellularOnly -> isCellular
                    else -> true
                }
            }
            .map { field -> DeviceDetailRow(field, com.fileapex.i18n.AppI18n.t("field_${field.name}"), valueFor(field)) }
    }

    private fun localizeCharging(raw: String): String {
        val token = raw.trim()
        if (token.isEmpty()) return "-"
        return when (token.lowercase()) {
            "full" -> AppI18n.t("charge_full")
            "ac" -> AppI18n.t("charge_ac")
            "usb" -> AppI18n.t("charge_usb")
            "wireless" -> AppI18n.t("charge_wireless")
            "discharging" -> AppI18n.t("charge_discharging")
            "unknown" -> AppI18n.t("unknown")
            "not available" -> AppI18n.t("not_available")
            else -> token
        }
    }

    private fun localizeNetworkType(raw: String): String {
        val token = raw.trim()
        if (token.isEmpty()) return "-"
        return when (token.lowercase()) {
            "wi-fi", "wifi" -> AppI18n.t("net_wifi")
            "ethernet" -> AppI18n.t("net_ethernet")
            "cellular" -> AppI18n.t("net_cellular")
            "unknown" -> AppI18n.t("unknown")
            else -> token
        }
    }

    private fun localizeThermal(raw: String): String {
        val token = raw.trim()
        if (token.isEmpty()) return "-"
        return when (token.lowercase()) {
            "nominal" -> AppI18n.t("thermal_nominal")
            "fair" -> AppI18n.t("thermal_fair")
            "serious" -> AppI18n.t("thermal_serious")
            "critical" -> AppI18n.t("thermal_critical")
            "unknown" -> AppI18n.t("unknown")
            "not available" -> AppI18n.t("not_available")
            else -> token
        }
    }
}

/** macOS hides the Wi-Fi name without a location grant and takes seconds to measure the rest, so a Mac never shows Wi-Fi rows. */
private const val MAC_PLATFORM = "Mac"
private val STORAGE_AND_UPTIME = setOf(DeviceDetailsFieldId.Storage, DeviceDetailsFieldId.Uptime, DeviceDetailsFieldId.LastBoot)

data class DeviceDetailRow(val field: DeviceDetailsFieldId, val label: String, val value: String)
