package com.fileapex.platform

import androidx.compose.runtime.Composable

enum class TransferHapticKind {
    Pickup,
    ZoneEnter,
    Commit,
    Arrival
}

@Composable
expect fun rememberTransferHaptics(): (TransferHapticKind) -> Unit
