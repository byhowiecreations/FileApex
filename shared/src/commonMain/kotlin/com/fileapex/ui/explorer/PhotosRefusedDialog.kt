package com.fileapex.ui.explorer

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.fileapex.i18n.stringRes
import com.fileapex.platform.LocalNetworkAccess

/** Says why Media stays closed and leads to the one place that can change it. */
@Composable
internal fun PhotosRefusedDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringRes("photos_denied_message")) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); LocalNetworkAccess.openSettings?.invoke() }) { Text(stringRes("local_network_open_settings")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}
