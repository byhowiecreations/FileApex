package com.fileapex.data.clipboard

import com.fileapex.domain.model.ClipboardPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide transfer clipboard (COPY on one device, PASTE on another).
 * Survives navigation between paired-device explorers within this process.
 * Supports one or more files from a multi-select COPY.
 */
object TransferClipboard {
    private val _payloads = MutableStateFlow<List<ClipboardPayload>>(emptyList())
    val payloads: StateFlow<List<ClipboardPayload>> = _payloads.asStateFlow()
    private val _moveOnPaste = MutableStateFlow(false)

    /** True after Cut: paste moves the items (this device only) and empties the clipboard. */
    val moveOnPaste: StateFlow<Boolean> = _moveOnPaste.asStateFlow()

    fun copy(payload: ClipboardPayload) {
        copyAll(listOf(payload))
    }

    fun copyAll(items: List<ClipboardPayload>) {
        require(items.isNotEmpty()) { "Clipboard copy requires at least one file" }
        if (_moveOnPaste.value) clear()
        val additions = items.distinctBy { it.clipKey() }
        val additionKeys = additions.map { it.clipKey() }.toSet()
        val kept = _payloads.value.filter { it.clipKey() !in additionKeys }
        _payloads.value = kept + additions
    }

    /** A cut set never mixes with copies: it replaces what was there. */
    fun cutAll(items: List<ClipboardPayload>) {
        require(items.isNotEmpty()) { "Clipboard cut requires at least one file" }
        _payloads.value = items.distinctBy { it.clipKey() }
        _moveOnPaste.value = true
    }

    fun dropPaths(paths: Set<String>) {
        if (paths.isEmpty()) return
        _payloads.value = _payloads.value.filter { it.remoteAbsolutePath !in paths }
    }

    fun peekAll(): List<ClipboardPayload> = _payloads.value

    fun clear() {
        _payloads.value = emptyList()
        _moveOnPaste.value = false
    }

    fun hasContent(): Boolean = _payloads.value.isNotEmpty()

    fun label(): String? {
        val items = _payloads.value
        if (items.isEmpty()) return null
        if (items.size == 1) return items.first().fileName
        return "${items.first().fileName} +${items.size - 1} more"
    }
}

private fun ClipboardPayload.clipKey(): String = sourceDeviceId + "\u0000" + remoteAbsolutePath
