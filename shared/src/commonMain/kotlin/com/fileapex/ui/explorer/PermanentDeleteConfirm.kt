package com.fileapex.ui.explorer

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.PermanentDeleteOffer

/** Asked when the trash could not take the items: the reason, then a plain choice between keeping them and deleting for good. */
@Composable
internal fun PermanentDeleteConfirm(offer: PermanentDeleteOffer, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val what = offer.names.singleOrNull() ?: AppI18n.plural("items_count", offer.names.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes("permanent_delete_title")) },
        text = { Text(stringRes("permanent_delete_body", offer.reason.trimEnd('.'), what)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringRes("delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes("cancel")) } }
    )
}
