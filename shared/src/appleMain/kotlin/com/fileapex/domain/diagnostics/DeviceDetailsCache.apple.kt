package com.fileapex.domain.diagnostics

import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.data.seal.SealedFiles
import com.fileapex.data.seal.SealedText
import com.fileapex.io.File
import com.fileapex.io.isFile
import com.fileapex.io.readText
import com.fileapex.platform.appSupportDirectory
import com.fileapex.util.cancellableCatching

private const val PURPOSE = "device-details"

private fun cacheFile() = File(File(appSupportDirectory()), "device-details.json")

actual internal fun readDeviceDetailsCacheRaw(): String? {
    val file = cacheFile()
    if (!file.isFile) return ""
    val stored = cancellableCatching("DeviceDetailsCache.apple: file.readText") { file.readText() }.getOrDefault("")
    if (stored.isEmpty()) return ""
    val plain = SealedText.open(PURPOSE, stored) ?: return null
    if (!stored.startsWith(FieldSealer.PREFIX)) writeDeviceDetailsCacheRaw(plain)
    return plain
}

actual internal fun writeDeviceDetailsCacheRaw(raw: String) {
    cancellableCatching("DeviceDetailsCache.apple: SealedFiles.writeFile") { SealedFiles.writeFile(cacheFile(), PURPOSE, raw) }
}
