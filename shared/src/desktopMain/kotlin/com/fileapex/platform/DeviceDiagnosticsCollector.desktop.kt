package com.fileapex.platform

import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.DeviceIdentityDiagnostics
import com.fileapex.domain.diagnostics.DiagnosticGroup
import com.fileapex.domain.diagnostics.DisplayDiagnostics
import com.fileapex.domain.diagnostics.MemoryDiagnostics
import com.fileapex.domain.diagnostics.NetworkDiagnostics
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.diagnostics.ProcessorDiagnostics
import com.fileapex.domain.diagnostics.StorageDiagnostics
import com.fileapex.domain.diagnostics.ThermalDiagnostics
import com.fileapex.domain.diagnostics.UptimeDiagnostics
import com.fileapex.util.cancellableCatching
import com.sun.management.OperatingSystemMXBean
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.io.File
import kotlin.text.Charsets
import java.lang.management.ManagementFactory
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.math.roundToInt

actual fun collectPlatformDeviceDiagnostics(groups: Set<DiagnosticGroup>?): PeerDeviceDiagnostics {
    fun <T> part(group: DiagnosticGroup, empty: T, read: () -> T): T =
        if (groups == null || group in groups) read() else empty
    return cancellableCatching("DeviceDiagnosticsCollector part") {
        PeerDeviceDiagnostics(
            collectedAtEpochMs = 0L,
            platform = readPlatformName(),
            device = part(DiagnosticGroup.Identity, DeviceIdentityDiagnostics(), ::readDeviceIdentity),
            processor = part(DiagnosticGroup.Processor, ProcessorDiagnostics(), ::readProcessor),
            display = part(DiagnosticGroup.Display, DisplayDiagnostics(), ::readDisplay),
            battery = part(DiagnosticGroup.Battery, BatteryDiagnostics(), ::readBattery),
            storage = part(DiagnosticGroup.Storage, StorageDiagnostics(), ::readStorage),
            network = part(DiagnosticGroup.Network, NetworkDiagnostics(), ::readNetwork),
            uptime = part(DiagnosticGroup.Uptime, UptimeDiagnostics(), ::readUptime),
            thermal = part(DiagnosticGroup.Thermal, ThermalDiagnostics(), ::readThermal),
            memory = part(DiagnosticGroup.Memory, MemoryDiagnostics(), ::readMemory)
        )
    }.getOrElse {
        PeerDeviceDiagnostics(
            collectedAtEpochMs = 0L,
            device = readDeviceIdentitySafe(),
            uptime = readUptimeSafe()
        )
    }
}

actual fun collectPlatformDeviceSummary(): PeerDeviceDiagnostics =
    cancellableCatching("DeviceDiagnosticsCollector collectPlatformDeviceSummary") {
        PeerDeviceDiagnostics(
            collectedAtEpochMs = 0L,
            platform = readPlatformName(),
            device = readDeviceIdentity(),
            battery = readBattery(),
            storage = readStorage(),
            uptime = readUptime(),
            memory = readMemory()
        )
    }.getOrElse {
        PeerDeviceDiagnostics(
            collectedAtEpochMs = 0L,
            device = readDeviceIdentitySafe(),
            uptime = readUptimeSafe()
        )
    }

actual fun collectFastBatteryDiagnostics(): BatteryDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector collectFastBatteryDiagnostics") { readBattery() }
        .getOrDefault(BatteryDiagnostics(chargingState = "Not available"))
}

/** Empty means the shared collector uses the plain platform label; Windows adds its edition. */
private fun readPlatformName(): String =
    if (DesktopPlatformPaths.isWindows()) {
        WindowsDiagnostics.platformName(WindowsRegistry, System.getProperty("os.name").orEmpty())
    } else {
        ""
    }

private fun readDeviceIdentitySafe(): DeviceIdentityDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readDeviceIdentitySafe") { readDeviceIdentity() }
        .getOrDefault(DeviceIdentityDiagnostics())
}

private fun readDeviceIdentity(): DeviceIdentityDiagnostics {
    val osName = System.getProperty("os.name").orEmpty()
    val osVersion = System.getProperty("os.version").orEmpty()
    if (DesktopPlatformPaths.isWindows()) return WindowsDiagnostics.identity(WindowsRegistry, osName, osVersion)
    val isMac = osName.contains("Mac", ignoreCase = true)
    val make = when {
        isMac -> "Apple"
        osName.isNotBlank() -> osName
        else -> "Unknown"
    }
    val model = when {
        isMac -> readSysctl("hw.model")
            ?: readSysctl("machdep.cpu.brand_string")
            ?: System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" }
        else -> System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" }
    }
    return DeviceIdentityDiagnostics(
        make = make,
        model = model,
        kernelVersion = osVersion.ifBlank { "Unknown" },
        osBuildVersion = listOf(osName, osVersion).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { "Unknown" }
    )
}

private fun readProcessor(): ProcessorDiagnostics {
    if (isMacOs()) return readMacProcessor()
    if (DesktopPlatformPaths.isWindows()) return WindowsDiagnostics.processor(WindowsRegistry, readGenericProcessor())
    return readGenericProcessor()
}

private fun readMacProcessor(): ProcessorDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readMacProcessor") {
        val brand = readSysctl("machdep.cpu.brand_string")
            ?: readSysctl("hw.model")
            ?: "Apple Silicon"
        val logical = readSysctlInt("hw.logicalcpu")
        val physical = readSysctlInt("hw.physicalcpu")
        val freqMhz = readSysctlInt("hw.cpufrequency_max")?.let { it / 1_000_000 }
        val frequencyScaling = freqMhz?.takeIf { it > 0 }?.let { "Up to ${it} MHz" } ?: "Not available"
        ProcessorDiagnostics(
            architecture = System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" },
            hardware = brand,
            activeCoreCount = physical ?: logical,
            totalCoreCount = logical,
            frequencyScaling = frequencyScaling
        )
    }.getOrDefault(readGenericProcessor())
}

private fun readGenericProcessor(): ProcessorDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readGenericProcessor") {
        val totalCores = Runtime.getRuntime().availableProcessors().takeIf { it > 0 }
        val os = ManagementFactory.getOperatingSystemMXBean()
        val extended = os as? OperatingSystemMXBean
        val hardware = (if (isMacOs()) readSysctl("machdep.cpu.brand_string") else null)
            ?: os.name.orEmpty()
        val loadPercent = cancellableCatching("DeviceDiagnosticsCollector readGenericProcessor 2") {
            extended?.cpuLoad?.takeIf { it >= 0.0 }?.let { (it * 100.0).roundToInt() }
        }.getOrNull()
        val frequencyScaling = when {
            loadPercent != null -> "CPU load ${loadPercent}%"
            else -> "Not available"
        }
        ProcessorDiagnostics(
            architecture = System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" },
            hardware = hardware.ifBlank { "Unknown" },
            activeCoreCount = totalCores,
            totalCoreCount = totalCores,
            frequencyScaling = frequencyScaling
        )
    }.getOrDefault(
        ProcessorDiagnostics(
            architecture = System.getProperty("os.arch").orEmpty().ifBlank { "Unknown" }
        )
    )
}

private fun readDisplay(): DisplayDiagnostics {
    val base = readDisplayBase()
    return when {
        DesktopPlatformPaths.isWindows() -> base.copy(gpus = WindowsDiagnostics.gpus(WindowsRegistry))
        DesktopPlatformPaths.isLinux() -> base.copy(gpus = LinuxGraphics.read())
        else -> base
    }
}

private fun readDisplayBase(): DisplayDiagnostics {
    if (isMacOs()) {
        readMacDisplayViaSystemProfiler()?.let { return it }
    }
    return cancellableCatching("DeviceDiagnosticsCollector readDisplayBase") {
        if (GraphicsEnvironment.isHeadless()) {
            readDisplayFromToolkit()
        } else {
            val device = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
            val bounds = device.defaultConfiguration.bounds
            val refreshRate = device.displayMode.refreshRate
                .takeIf { it > 0 }
                ?.toFloat()
            DisplayDiagnostics(
                resolution = "${bounds.width} x ${bounds.height}",
                refreshRateHz = refreshRate,
                brightnessPercent = null
            )
        }
    }.getOrElse { readDisplayFromToolkit() }
}

private fun readMacDisplayViaSystemProfiler(): DisplayDiagnostics? {
    val output = readCommandOutput("system_profiler", "SPDisplaysDataType", "-json").orEmpty()
    if (output.isBlank()) return null
    val resolutionLine = Regex(""""_spdisplays_resolution"\s*:\s*"([^"]+)"""")
        .find(output)
        ?.groupValues
        ?.get(1)
        ?.trim()
        .orEmpty()
    if (resolutionLine.isBlank()) {
        val fallback = Regex(""""_spdisplays_pixels"\s*:\s*"(\d+\s*x\s*\d+)"""")
            .find(output)
            ?.groupValues
            ?.get(1)
            ?.trim()
            .orEmpty()
        if (fallback.isBlank()) return null
        return DisplayDiagnostics(resolution = fallback, refreshRateHz = null, gpus = MacGraphics.parse(output))
    }
    val atIndex = resolutionLine.indexOf('@')
    val resolution = if (atIndex > 0) {
        resolutionLine.substring(0, atIndex).trim()
    } else {
        resolutionLine
    }
    val refreshRateHz = Regex("""@?\s*([\d.]+)\s*Hz""", RegexOption.IGNORE_CASE)
        .find(resolutionLine)
        ?.groupValues
        ?.get(1)
        ?.toFloatOrNull()
    return DisplayDiagnostics(
        resolution = resolution,
        refreshRateHz = refreshRateHz?.takeIf { it > 0f },
        gpus = MacGraphics.parse(output)
    )
}

private fun readDisplayFromToolkit(): DisplayDiagnostics {
    if (!DesktopDisplayEnv.awtUsable()) return DisplayDiagnostics()
    return cancellableCatching("DeviceDiagnosticsCollector readDisplayFromToolkit") {
        val size = Toolkit.getDefaultToolkit().screenSize
        DisplayDiagnostics(
            resolution = "${size.width} x ${size.height}",
            refreshRateHz = null,
            brightnessPercent = null
        )
    }.getOrDefault(DisplayDiagnostics())
}

private fun readBattery(): BatteryDiagnostics {
    if (isMacOs()) {
        return readMacBattery()
    }
    return BatteryDiagnostics(chargingState = "Not available")
}

private fun readMacBattery(): BatteryDiagnostics {
    val output = readCommandOutput("pmset", "-g", "batt").orEmpty()
    if (output.isBlank() || !output.contains("InternalBattery", ignoreCase = true)) {
        return BatteryDiagnostics(chargingState = "Not available")
    }
    val percent = Regex("""(\d+)%""").find(output)?.groupValues?.get(1)?.toIntOrNull()
    val chargingState = when {
        output.contains("finishing charge", ignoreCase = true) -> "Full"
        output.contains("; charging;", ignoreCase = true) -> "AC"
        output.contains("drawing from 'AC Power'", ignoreCase = true) &&
            !output.contains("discharging", ignoreCase = true) -> "AC"
        output.contains("discharging", ignoreCase = true) -> "Discharging"
        output.contains("drawing from 'Battery Power'", ignoreCase = true) -> "Discharging"
        else -> "Unknown"
    }
    val isLowPower = readCommandOutput("pmset", "-g")?.contains(Regex("""lowpowermode\s+1""")) == true
    return BatteryDiagnostics(
        levelPercent = percent,
        chargingState = chargingState,
        lowPowerMode = isLowPower
    )
}

private fun readStorage(): StorageDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readStorage") {
        val home = File(System.getProperty("user.home").orEmpty().ifBlank { "/" })
        val total = home.totalSpace.takeIf { it > 0L }
        val free = home.freeSpace.takeIf { it >= 0L }
        if (total == null || free == null) {
            StorageDiagnostics()
        } else {
            StorageDiagnostics(
                usedBytes = (total - free).coerceAtLeast(0L),
                totalBytes = total
            )
        }
    }.getOrDefault(StorageDiagnostics())
}

private fun readNetwork(): NetworkDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readNetwork") {
        val activeInterface = findActiveNetworkInterface() ?: return@cancellableCatching NetworkDiagnostics(
            interfaceType = "Unknown"
        )
        val interfaceName = activeInterface.name
        val interfaceType = classifyInterfaceType(interfaceName, activeInterface.displayName)
        when (interfaceType) {
            "Wi-Fi" -> readWifiNetwork(interfaceName)
            "Ethernet" -> NetworkDiagnostics(interfaceType = "Ethernet")
            else -> NetworkDiagnostics(interfaceType = interfaceType.ifBlank { "Unknown" })
        }
    }.getOrDefault(NetworkDiagnostics(interfaceType = "Unknown"))
}

private fun findActiveNetworkInterface(): NetworkInterface? {
    return cancellableCatching("DeviceDiagnosticsCollector findActiveNetworkInterface") {
        NetworkInterface.getNetworkInterfaces()
            .toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback && !isVirtualLanInterface(it) }
            .sortedWith(compareBy({ desktopInterfaceTier(it.name) }, { it.name }))
            .firstOrNull { iface ->
                iface.inetAddresses.toList().any { address ->
                    address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.hostAddress.orEmpty().startsWith("169.254.")
                }
            }
    }.getOrNull()
}

private fun classifyInterfaceType(name: String, displayName: String?): String {
    val lowered = name.lowercase()
    val display = displayName?.lowercase().orEmpty()
    return when {
        lowered.startsWith("eth") || display.contains("ethernet") -> "Ethernet"
        lowered.matches(Regex("en\\d+")) ||
            lowered.startsWith("wlan") ||
            display.contains("wi-fi") ||
            display.contains("wifi") ||
            display.contains("wireless") -> "Wi-Fi"
        else -> "Unknown"
    }
}

private fun readWifiNetwork(interfaceName: String): NetworkDiagnostics {
    if (DesktopPlatformPaths.isWindows()) return WindowsDiagnostics.wifi()
    return NetworkDiagnostics(interfaceType = "Wi-Fi")
}

private fun readMacBootEpochMs(): Long? {
    val output = readCommandOutput("/usr/sbin/sysctl", "-n", "kern.boottime").orEmpty()
    val sec = Regex("sec\\s*=\\s*(\\d+)").find(output)?.groupValues?.get(1)?.toLongOrNull() ?: return null
    return sec * 1000L
}

private fun readSysctlInt(name: String): Int? = readSysctl(name)?.toIntOrNull()

private fun readSysctlLong(name: String): Long? = readSysctl(name)?.toLongOrNull()

private fun isMacOs(): Boolean =
    System.getProperty("os.name").orEmpty().contains("Mac", ignoreCase = true)

private fun readUptimeSafe(): UptimeDiagnostics =
    cancellableCatching("DeviceDiagnosticsCollector readUptimeSafe") { readUptime() }.getOrDefault(UptimeDiagnostics())

private fun readUptime(): UptimeDiagnostics {
    if (isMacOs()) return readMacUptime()
    return readGenericUptime()
}

private fun readMacUptime(): UptimeDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readMacUptime") {
        val bootEpochMs = readMacBootEpochMs()
        if (bootEpochMs != null && bootEpochMs > 0L) {
            val uptimeMs = (System.currentTimeMillis() - bootEpochMs).coerceAtLeast(0L)
            UptimeDiagnostics(uptimeMs = uptimeMs, bootEpochMs = bootEpochMs)
        } else {
            readGenericUptime()
        }
    }.getOrDefault(readGenericUptime())
}

private fun readGenericUptime(): UptimeDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readGenericUptime") {
        val uptimeMs = ManagementFactory.getRuntimeMXBean().uptime
        val bootEpochMs = (System.currentTimeMillis() - uptimeMs).coerceAtLeast(0L)
        UptimeDiagnostics(uptimeMs = uptimeMs, bootEpochMs = bootEpochMs)
    }.getOrDefault(UptimeDiagnostics())
}

private fun readThermal(): ThermalDiagnostics {
    return ThermalDiagnostics(state = "Not available", temperatureCelsius = null)
}

private fun readMemory(): MemoryDiagnostics {
    if (isMacOs()) return readMacMemory()
    return readGenericMemory()
}

private fun readMacMemory(): MemoryDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readMacMemory") {
        val total = readSysctlLong("hw.memsize")
        val pageSize = readSysctlLong("hw.pagesize") ?: 4096L
        val vmStat = readCommandOutput("vm_stat").orEmpty()
        val freePages = Regex("Pages free:\\s+(\\d+)").find(vmStat)?.groupValues?.get(1)?.toLongOrNull()
        val inactivePages = Regex("Pages inactive:\\s+(\\d+)").find(vmStat)?.groupValues?.get(1)?.toLongOrNull()
        val available = if (freePages != null) {
            (freePages + (inactivePages ?: 0L)) * pageSize
        } else {
            null
        }
        val used = if (total != null && available != null) (total - available).coerceAtLeast(0L) else null
        if (total != null) {
            MemoryDiagnostics(totalBytes = total, availableBytes = available, usedBytes = used)
        } else {
            readGenericMemory()
        }
    }.getOrDefault(readGenericMemory())
}

private fun readGenericMemory(): MemoryDiagnostics {
    return cancellableCatching("DeviceDiagnosticsCollector readGenericMemory") {
        val os = ManagementFactory.getOperatingSystemMXBean()
        val extended = os as? OperatingSystemMXBean
        val total = extended?.totalMemorySize?.takeIf { it > 0L }
        val free = extended?.freeMemorySize?.takeIf { it >= 0L }
        val used = if (total != null && free != null) (total - free).coerceAtLeast(0L) else null
        MemoryDiagnostics(
            totalBytes = total,
            availableBytes = free,
            usedBytes = used
        )
    }.getOrDefault(MemoryDiagnostics())
}

private fun readSysctl(name: String): String? {
    return readCommandOutput("/usr/sbin/sysctl", "-n", name)?.takeIf { it.isNotEmpty() }
}

internal fun readCommandOutput(vararg command: String): String? {
    return cancellableCatching("DeviceDiagnosticsCollector readCommandOutput") {
        ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
            .inputStream
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText().trim() }
            .takeIf { it.isNotEmpty() }
    }.getOrNull()
}

private fun isVirtualLanInterface(iface: NetworkInterface): Boolean {
    val name = iface.name.lowercase()
    val display = iface.displayName?.lowercase().orEmpty()
    if (name.startsWith("lo") ||
        name.startsWith("utun") ||
        name.startsWith("awdl") ||
        name.startsWith("llw") ||
        name.startsWith("gif") ||
        name.startsWith("stf")
    ) {
        return true
    }
    if (name.startsWith("bridge") && !name.matches(Regex("en\\d+"))) {
        return true
    }
    val virtualTokens = listOf(
        "docker",
        "vbox",
        "vmnet",
        "vether",
        "hyper-v",
        "virtualbox",
        "vmware",
        "parallels",
        "virtual",
        "tun",
        "tap"
    )
    return virtualTokens.any { token -> name.contains(token) || display.contains(token) }
}

private fun desktopInterfaceTier(name: String): Int {
    val lowered = name.lowercase()
    return when {
        lowered.matches(Regex("en\\d+")) -> 0
        lowered.startsWith("eth") -> 0
        lowered.contains("ethernet") -> 0
        lowered.startsWith("wlan") -> 1
        lowered.contains("wi-fi") || lowered.contains("wifi") -> 1
        else -> 2
    }
}
