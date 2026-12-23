package com.fileapex.domain.devices

import androidx.compose.ui.graphics.ImageBitmap
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import com.fileapex.data.seal.SealedFiles
import com.fileapex.io.File
import com.fileapex.io.delete
import com.fileapex.platform.decodeImageBytes
import com.fileapex.platform.encodePng
import com.fileapex.util.AccessOrderedMap
import com.fileapex.util.Base64Std
import com.fileapex.util.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * One sealed file per device id in [directory]. The file name is a hash of the id, so an id can never name a path, and the
 * id is bound into the seal. Decoded icons are kept in a small cache so a screen of cards does not read the disk again.
 */
class SealedFileDeviceIconStore(private val directory: File) : DeviceIconStore {
    private val lock = Lock()
    private val cache = AccessOrderedMap<String, ImageBitmap>(MAX_CACHED)
    private val versionFlow = MutableStateFlow(0)
    override val version: StateFlow<Int> = versionFlow.asStateFlow()

    private fun file(deviceId: String): File = File(directory, "${sha256Hex(deviceId.encodeToByteArray()).take(32)}.icon")

    private fun purpose(deviceId: String) = "device_icon:$deviceId"

    override fun get(deviceId: String): ImageBitmap? {
        lock.withLock { cache[deviceId] }?.let { return it }
        val text = SealedFiles.readFile(file(deviceId), purpose(deviceId))
        if (text.isBlank()) return null
        val bytes = try {
            Base64Std.decode(text)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val bitmap = decodeImageBytes(bytes, MAX_EDGE) ?: return null
        lock.withLock { cache[deviceId] = bitmap }
        return bitmap
    }

    override suspend fun save(deviceId: String, bitmap: ImageBitmap): Boolean = withContext(Dispatchers.IO) {
        val bytes = encodePng(bitmap) ?: return@withContext false
        val written = SealedFiles.writeFile(file(deviceId), purpose(deviceId), Base64Std.encode(bytes))
        if (written) {
            lock.withLock { cache[deviceId] = bitmap }
            versionFlow.value += 1
        }
        written
    }

    override fun remove(deviceId: String) {
        file(deviceId).delete()
        lock.withLock { cache.remove(deviceId) }
        versionFlow.value += 1
    }

    private companion object {
        const val MAX_CACHED = 32
        const val MAX_EDGE = 512
    }
}
