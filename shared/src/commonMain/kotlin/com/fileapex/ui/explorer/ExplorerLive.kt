package com.fileapex.ui.explorer

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class ExplorerLive {
    var toolsOpen by mutableStateOf(false)
    var favoritesOpen by mutableStateOf(false)
    var pinText by mutableStateOf("")
    val snackbarHostState = SnackbarHostState()
}
