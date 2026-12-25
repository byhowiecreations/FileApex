package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.stringRes
import com.fileapex.platform.LocalFileDetails
import com.fileapex.platform.readLocalFileDetails
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** Get Info for one item; [deviceName] is set when it is on another device. */
@Composable
internal fun ItemInfoDialog(item: RemoteFileItem, local: Boolean, photosAlbum: String?, deviceName: String?, onClose: () -> Unit) {
    val details by produceState<LocalFileDetails?>(null, item.absolutePath, local) {
        if (local) value = withContext(Dispatchers.IO) {
            cancellableCatching("ItemInfoDialog readLocalFileDetails") { readLocalFileDetails(item.absolutePath) }.getOrNull()
        }
    }
    val rows = ItemInfo.rows(item, details, photosAlbum) + listOfNotNull(
        deviceName?.let { ItemInfoRow(stringRes("info_device_label"), it) },
        ItemInfoRow(stringRes("info_where_label"), ItemInfo.place(item, photosAlbum))
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.name) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(row.label, Modifier.width(96.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(row.value, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringRes("close")) } }
    )
}
