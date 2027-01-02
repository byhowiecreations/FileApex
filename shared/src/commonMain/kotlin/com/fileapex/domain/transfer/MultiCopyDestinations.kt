package com.fileapex.domain.transfer

import com.fileapex.platform.UniqueFileNames
import com.fileapex.platform.storableLocalPath
import com.fileapex.util.PathUtils
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** Where each source of a send lands on each device. A later cancel has to arrive at the same paths. */
internal object MultiCopyDestinations {
    fun preferredPath(source: MultiCopySource, device: MultiCopyDeviceOption): String =
        PathUtils.join(device.destinationRoot, source.relativeDestPath)

    fun of(
        source: MultiCopySource,
        selectedDevices: List<MultiCopyDeviceOption>
    ): List<MultiCopyDestination> = selectedDevices.map { option ->
        val preferred = preferredPath(source, option)
        if (option.isLocal) {
            val safePreferred = storableLocalPath(preferred)
            SystemFileSystem.createDirectories(Path(option.destinationRoot))
            val target = if (source.isDirectory) {
                safePreferred.also { SystemFileSystem.createDirectories(Path(it)) }
            } else {
                UniqueFileNames.resolve(safePreferred).also { resolved ->
                    Path(resolved).parent?.let { SystemFileSystem.createDirectories(it) }
                }
            }
            MultiCopyDestination.LocalDevice(
                deviceId = option.deviceId,
                deviceName = option.deviceName,
                absolutePath = target
            )
        } else {
            MultiCopyDestination.RemoteDevice(
                deviceId = option.deviceId,
                deviceName = option.deviceName,
                host = option.host,
                port = option.port,
                absolutePath = preferred
            )
        }
    }

    /**
     * Concurrent workers would race on one part file when two flat sources share a name,
     * so later duplicates get the usual `name (n).ext` before anything is scheduled.
     */
    fun distinct(sources: List<MultiCopySource>): List<MultiCopySource> {
        val taken = HashSet<String>()
        return sources.map { source ->
            val key = source.relativeDestPath.lowercase()
            if (taken.add(key) || source.isDirectory) return@map source
            val folder = source.relativeDestPath.substringBeforeLast('/', missingDelimiterValue = "")
            val name = source.relativeDestPath.substringAfterLast('/')
            var index = 1
            var candidate: String
            do {
                val numbered = UniqueFileNames.numbered(name, index++)
                candidate = if (folder.isEmpty()) numbered else "$folder/$numbered"
            } while (!taken.add(candidate.lowercase()))
            when (source) {
                is MultiCopySource.Local -> source.copy(relativeDestPath = candidate)
                is MultiCopySource.Remote -> source.copy(relativeDestPath = candidate)
            }
        }
    }
}
