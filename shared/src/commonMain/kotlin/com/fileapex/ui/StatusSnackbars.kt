package com.fileapex.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.DevicesUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Shows the Devices view model's status, error and details-hint messages on the screen's snackbar. */
@Composable
fun DevicesSnackbars(
    state: DevicesUiState,
    host: SnackbarHostState,
    progressShownElsewhere: Boolean,
    onShown: () -> Unit
) {
    LaunchedEffect(state.statusMessage, state.errorMessage) {
        state.statusMessage?.let {
            if (shouldShowStatusSnackbar(progressShownElsewhere)) host.showSnackbar(it)
            onShown()
        }
        state.errorMessage?.let {
            host.showSnackbar(it)
            onShown()
        }
    }
    // The connection to a device is being made: the snackbar stays until the effect is cancelled by the name clearing.
    val accessing = state.connectingDeviceName?.let { stringRes("accessing_device", it) }
    LaunchedEffect(accessing) {
        accessing?.let { host.showSnackbar(it, duration = SnackbarDuration.Indefinite) }
    }
    // Cancelling this effect when the hint clears is what takes the snackbar down.
    LaunchedEffect(state.detailsHint) {
        state.detailsHint?.let { host.showSnackbar(it, duration = SnackbarDuration.Long) }
    }
}

/** Announces a send that just started, for as long as no transfer banner shows it. */
@Composable
internal fun SendingSnackbar(message: String?, host: SnackbarHostState, progressShownElsewhere: Boolean, onShown: () -> Unit) {
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        if (!progressShownElsewhere) {
            host.showSnackbar(message)
        } else if (shouldShowStatusSnackbar(progressShownElsewhere = true)) {
            val snackbar = launch { host.showSnackbar(message) }
            val bannerTakesOver = launch {
                TransferActivityGuard.isTransferActiveFlow.first { it }
                snackbar.cancel()
            }
            snackbar.join()
            bannerTakesOver.cancel()
        }
        onShown()
    }
}
