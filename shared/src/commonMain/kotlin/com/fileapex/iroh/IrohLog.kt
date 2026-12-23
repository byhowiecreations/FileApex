package com.fileapex.iroh

import com.fileapex.util.TimeUtils
import com.fileapex.util.formatClockTime
import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.concurrent.Volatile
import com.fileapex.util.AddressRedaction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object IrohLog {
    private val monitor = Lock()
    private const val MAX_LINES = 60
    private val lines = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = lines.asStateFlow()

    fun add(message: String) {
        val line = "${formatClockTime(TimeUtils.now())} ${AddressRedaction.redact(message)}"
        println("Iroh: $line")
        monitor.withLock {
            lines.value = (lines.value + line).takeLast(MAX_LINES)
        }
    }

    /** Maps a full endpoint id to a device name, or null when unknown. Set by the runtime. */
    @Volatile
    var labeler: (String) -> String? = { null }

    fun short(id: String): String {
        val key = id.take(8)
        val name = labeler(id)
        return if (name.isNullOrBlank()) key else "$name ($key)"
    }
}
