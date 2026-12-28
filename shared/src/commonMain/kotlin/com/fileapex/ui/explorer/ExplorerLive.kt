package com.fileapex.ui.explorer

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fileapex.presentation.explorer.ExplorerScrollMemory
import com.fileapex.ui.KeptState

internal class ExplorerLive {
    private var tools by mutableStateOf<KeptState?>(null)
    /** What is open in Tools; each opening starts fresh. */
    val toolsKept: KeptState? get() = tools
    var toolsOpen: Boolean
        get() = tools != null
        set(open) {
            tools = if (open) tools ?: KeptState() else null
        }
    var favoritesOpen by mutableStateOf(false)
    var pinText by mutableStateOf("")
    val scrollMemory = ExplorerScrollMemory()
    val snackbarHostState = SnackbarHostState()
}
