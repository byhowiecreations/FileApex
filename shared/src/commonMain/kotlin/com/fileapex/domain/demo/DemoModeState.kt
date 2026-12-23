package com.fileapex.domain.demo

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.io.File
import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.DeviceIdentityDiagnostics
import com.fileapex.domain.diagnostics.MemoryDiagnostics
import com.fileapex.domain.diagnostics.NetworkDiagnostics
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.diagnostics.ProcessorDiagnostics
import com.fileapex.domain.diagnostics.StorageDiagnostics
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.presence.RouteKind
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.platform.collectAppDiagnostics
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.update.currentAppVersionCode
import com.fileapex.update.currentAppVersionName
import com.fileapex.util.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object DemoModeState {
    private const val IPHONE = "iOS"
    private val _isDemoModeActive = MutableStateFlow(false)
    val isDemoModeActive = _isDemoModeActive.asStateFlow()

    /** The iPhone app pairs its demo with an iPad: the App Store does not take an app that shows other phone platforms. */
    internal fun demoRows(platformLabel: String): List<DeviceListRow> {
        val versionName = currentAppVersionName()
        val versionCode = currentAppVersionCode()
        return listOf(
            DeviceListRow(
                deviceId = "demo_macbook",
                deviceName = "MacBook Pro 16\"",
                online = true,
                appVersion = versionName,
                appVersionCode = versionCode,
                os = "macOS",
                platform = "Desktop",
                deviceMake = "Apple",
                deviceModel = "MacBookPro18,1",
                reachedBy = RouteKind.Lan
            ),
            if (platformLabel == IPHONE) {
                DeviceListRow(
                    deviceId = "demo_tablet",
                    deviceName = "iPad",
                    online = true,
                    appVersion = versionName,
                    appVersionCode = versionCode,
                    os = "ios",
                    platform = IPHONE,
                    deviceMake = "Apple",
                    deviceModel = "iPad16,3",
                    reachedBy = RouteKind.Lan
                )
            } else {
                DeviceListRow(
                    deviceId = "demo_tablet",
                    deviceName = "Pixel Tablet",
                    online = true,
                    appVersion = versionName,
                    appVersionCode = versionCode,
                    os = "Android",
                    platform = "Android",
                    deviceMake = "Google",
                    deviceModel = "Pixel Tablet",
                    reachedBy = RouteKind.Lan
                )
            }
        )
    }

    private val _demoDeviceRows = MutableStateFlow(demoRows(currentPlatformLabel()))
    val demoDeviceRows: StateFlow<List<DeviceListRow>> = _demoDeviceRows.asStateFlow()

    fun launchDemo() {
        _demoDeviceRows.value = demoRows(currentPlatformLabel())
        _isDemoModeActive.value = true
    }

    fun exitDemo() {
        _isDemoModeActive.value = false
    }

    fun isDemoDeviceId(deviceId: String): Boolean = deviceId.startsWith("demo_")

    fun renameDemoDevice(deviceId: String, newName: String) {
        _demoDeviceRows.value = _demoDeviceRows.value.map {
            if (it.deviceId == deviceId) it.copy(deviceName = newName) else it
        }
    }

    fun removeDemoDevice(deviceId: String) {
        _demoDeviceRows.value = _demoDeviceRows.value.filter { it.deviceId != deviceId }
    }

    fun getDemoDeviceDiagnostics(deviceId: String): PeerDeviceDiagnostics {
        val now = TimeUtils.now()
        val isTablet = deviceId == "demo_tablet"
        val row = _demoDeviceRows.value.firstOrNull { it.deviceId == deviceId }
        val displayName = row?.deviceName ?: demoName(deviceId)

        return if (isTablet) {
            demoTabletDiagnostics(currentPlatformLabel(), displayName)
        } else {
            PeerDeviceDiagnostics(
                collectedAtEpochMs = now,
                platform = "macOS",
                device = DeviceIdentityDiagnostics(
                    make = "Apple",
                    model = displayName,
                    kernelVersion = "Darwin 23.4.0",
                    osBuildVersion = "macOS Sonoma 14.4.1"
                ),
                processor = ProcessorDiagnostics(
                    architecture = "aarch64",
                    hardware = "Apple M1 Pro",
                    activeCoreCount = 10,
                    totalCoreCount = 10
                ),
                battery = BatteryDiagnostics(
                    levelPercent = 94,
                    chargingState = "AC",
                    temperatureCelsius = 31.0,
                    lowPowerMode = false
                ),
                storage = StorageDiagnostics(
                    usedBytes = 312_000_000_000L,
                    totalBytes = 1_000_000_000_000L
                ),
                network = NetworkDiagnostics(interfaceType = "Wi-Fi"),
                memory = MemoryDiagnostics(
                    totalBytes = 16_000_000_000L,
                    availableBytes = 6_400_000_000L,
                    usedBytes = 9_600_000_000L
                ),
                app = collectAppDiagnostics()
            )
        }
    }

    private fun demoName(deviceId: String): String =
        demoRows(currentPlatformLabel()).firstOrNull { it.deviceId == deviceId }?.deviceName ?: "MacBook Pro 16\""

    internal fun demoTabletDiagnostics(platformLabel: String, displayName: String): PeerDeviceDiagnostics {
        if (platformLabel == IPHONE) return PeerDeviceDiagnostics(
            collectedAtEpochMs = TimeUtils.now(),
            platform = IPHONE,
            device = DeviceIdentityDiagnostics(
                make = "Apple",
                model = displayName,
                kernelVersion = "Darwin 27.3.0",
                osBuildVersion = "iPadOS 27.3"
            ),
            processor = ProcessorDiagnostics(
                architecture = "arm64",
                hardware = "Apple M4",
                activeCoreCount = 10,
                totalCoreCount = 10
            ),
            battery = BatteryDiagnostics(
                levelPercent = 88,
                chargingState = "Discharging",
                lowPowerMode = false
            ),
            network = NetworkDiagnostics(interfaceType = "Wi-Fi"),
            memory = MemoryDiagnostics(
                totalBytes = 8_000_000_000L,
                availableBytes = 3_100_000_000L,
                usedBytes = 4_900_000_000L
            ),
            app = collectAppDiagnostics()
        )
        return PeerDeviceDiagnostics(
            collectedAtEpochMs = TimeUtils.now(),
            platform = "Android",
            device = DeviceIdentityDiagnostics(
                make = "Google",
                model = displayName,
                kernelVersion = "5.15.137-android14-11-g6333bbba",
                osBuildVersion = "Android 14 (AP2A.240805.005)"
            ),
            processor = ProcessorDiagnostics(
                architecture = "arm64-v8a",
                hardware = "Google Tensor G2",
                activeCoreCount = 8,
                totalCoreCount = 8
            ),
            battery = BatteryDiagnostics(
                levelPercent = 88,
                chargingState = "Discharging",
                temperatureCelsius = 28.5,
                lowPowerMode = false
            ),
            storage = StorageDiagnostics(
                usedBytes = 46_000_000_000L,
                totalBytes = 128_000_000_000L
            ),
            network = NetworkDiagnostics(interfaceType = "Wi-Fi"),
            memory = MemoryDiagnostics(
                totalBytes = 8_000_000_000L,
                availableBytes = 3_100_000_000L,
                usedBytes = 4_900_000_000L
            ),
            app = collectAppDiagnostics()
        )
    }

    fun getBrowseTarget(deviceId: String): BrowseTarget.Demo {
        val name = _demoDeviceRows.value.firstOrNull { it.deviceId == deviceId }?.deviceName
            ?: demoName(deviceId)
        return BrowseTarget.Demo(deviceId = deviceId, displayName = name)
    }

    fun getDemoDirectories(path: String): List<RemoteFileItem> {
        val normalized = path.trimEnd('/')
        return if (normalized.isEmpty() || normalized == "/") {
            listOf(
                RemoteFileItem(
                    name = "Documents",
                    absolutePath = "/Documents",
                    sizeBytes = 0L,
                    lastModified = 1775000000000L,
                    isDirectory = true,
                    mimeType = "inode/directory"
                ),
                RemoteFileItem(
                    name = "Photos",
                    absolutePath = "/Photos",
                    sizeBytes = 0L,
                    lastModified = 1775000000000L,
                    isDirectory = true,
                    mimeType = "inode/directory"
                ),
                RemoteFileItem(
                    name = "Notes",
                    absolutePath = "/Notes",
                    sizeBytes = 0L,
                    lastModified = 1775000000000L,
                    isDirectory = true,
                    mimeType = "inode/directory"
                )
            )
        } else {
            emptyList()
        }
    }

    fun getDemoFiles(path: String): List<RemoteFileItem> {
        val normalized = path.trimEnd('/')
        return when (normalized) {
            "/Documents" -> listOf(
                RemoteFileItem(
                    name = "Project_Summary.pdf",
                    absolutePath = "/Documents/Project_Summary.pdf",
                    sizeBytes = 142_000L,
                    lastModified = 1775000000000L,
                    isDirectory = false,
                    mimeType = "application/pdf"
                )
            )
            "/Photos" -> listOf(
                RemoteFileItem(
                    name = "Sample_Photo.jpg",
                    absolutePath = "/Photos/Sample_Photo.jpg",
                    sizeBytes = 85_000L,
                    lastModified = 1775000000000L,
                    isDirectory = false,
                    mimeType = "image/jpeg"
                )
            )
            "/Notes" -> listOf(
                RemoteFileItem(
                    name = "Quick_Demo.txt",
                    absolutePath = "/Notes/Quick_Demo.txt",
                    sizeBytes = 12_000L,
                    lastModified = 1775000000000L,
                    isDirectory = false,
                    mimeType = "text/plain"
                )
            )
            else -> emptyList()
        }
    }

    const val DEMO_TXT_CONTENT: String = """Welcome to FileApex!

This is a simulated demo file showing how FileApex transfers documents and media across your local Wi-Fi without cloud servers or tracking.

Pair your real devices to transfer at full LAN speed."""

    const val DEMO_PDF_CONTENT: String = """FileApex, Local P2P Ecosystem File Manager

FileApex seamlessly syncs, manages, and broadcasts files across Android devices, Mac, and Windows.

Key Features:
• Local-first P2P Explorer: Browse and move files between paired Android, macOS, and Windows devices on the same LAN.
• Multi-Target File Broadcasting: Push files to multiple online devices simultaneously.
• Smart Receive Folder: Incoming files automatically route to Download/FileApex/ (Android) or ~/Downloads/FileApex/ (Desktop).
• QR Code or Local Join: Pair devices instantly without typing IP addresses.
• Cross-Platform Clipboard Sharing: Sync text and URLs across all paired devices (opt-in).
• Bulletin Board: Send text messages and file attachments in one shared hub.
• Privacy & Security: File transfers stay 100% on your local Wi-Fi network with zero cloud storage dependencies."""

    private const val DEMO_PDF_CONTENT_IPHONE: String = """FileApex, Local P2P Ecosystem File Manager

FileApex sends, browses, and shares files between your iPhone, iPad, and computers.

Key Features:
• Local-first P2P Explorer: Browse files on your paired devices over the same Wi-Fi.
• Send to Several Devices: Send files to more than one online device at once.
• One Receive Folder: Received files are in the Files app, in the FileApex folder.
• QR Code or 6-Digit Code: Pair devices without typing IP addresses.
• Clipboard Sharing: Send text and links to your paired devices.
• Bulletin Board: Post text and file attachments in one shared place.
• Privacy & Security: File transfers stay on your local Wi-Fi network, with no cloud storage."""

    const val DEMO_PHOTO_CONTENT: String = """Sample Photo (Demo Mode)

File Name: Sample_Photo.jpg
Size: 85 KB
Format: JPEG Image

Tap 'Download' below to simulate a real-time LAN transfer to this device with live speed and progress tracking."""

    fun getDemoPreviewText(fileName: String, platformLabel: String = currentPlatformLabel()): String {
        return when {
            fileName.endsWith(".jpg", ignoreCase = true) || fileName.endsWith(".jpeg", ignoreCase = true) || fileName.endsWith(".png", ignoreCase = true) -> DEMO_PHOTO_CONTENT
            fileName.endsWith(".pdf", ignoreCase = true) -> if (platformLabel == IPHONE) DEMO_PDF_CONTENT_IPHONE else DEMO_PDF_CONTENT
            fileName.endsWith(".txt", ignoreCase = true) -> DEMO_TXT_CONTENT
            else -> "Sample preview for $fileName (Demo Mode)"
        }
    }

    fun getDemoPreviewBytes(fileName: String): ByteArray {
        return getDemoPreviewText(fileName).encodeToByteArray()
    }

    fun simulateTransfer(
        item: RemoteFileItem,
        scope: CoroutineScope,
        onComplete: () -> Unit = {}
    ) {
        scope.launch(Dispatchers.Default) {
            TransferActivityGuard.beginTransfer(
                fileName = item.name,
                destinationDeviceName = "MacBook Pro 16\"",
                deviceId = "demo_device"
            )
            try {
                val totalBytes = item.sizeBytes
                val steps = 10
                for (i in 1..steps) {
                    val progressBytes = (totalBytes * i) / steps
                    TransferActivityGuard.updateProgress(
                        sentBytes = progressBytes,
                        totalBytes = totalBytes,
                        deviceId = "demo_device"
                    )
                    delay(150L)
                }
            } finally {
                TransferActivityGuard.endTransfer("demo_device")
                launch(Dispatchers.Main) {
                    onComplete()
                }
            }
        }
    }
}
