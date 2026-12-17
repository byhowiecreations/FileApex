package com.fileapex.platform

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.fileapex.di.FileApexServices

@Composable
actual fun rememberTransferHaptics(): (TransferHapticKind) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { kind -> performAndroidTransferHaptic(view, kind) }
    }
}

internal fun performAndroidTransferHaptic(view: View, kind: TransferHapticKind) {
    if (!FileApexServices.settings.transferEffects.hapticFeedbackEnabled.value) return
    val constant = when (kind) {
        TransferHapticKind.Pickup -> HapticFeedbackConstants.LONG_PRESS
        TransferHapticKind.ZoneEnter -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.GESTURE_START
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        TransferHapticKind.Commit, TransferHapticKind.Arrival -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
    }
    if (!view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }
}
