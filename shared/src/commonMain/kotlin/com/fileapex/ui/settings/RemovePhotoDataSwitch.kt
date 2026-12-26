package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes

/** One choice for friends and guest links alike, shown wherever either is set up. */
@Composable
internal fun RemovePhotoDataSwitch(modifier: Modifier = Modifier, short: Boolean = false) {
    val friends = FileApexServices.settings.friends
    val on by friends.removePhotoData.collectAsState()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringRes("remove_photo_data"), fontWeight = FontWeight.Medium)
            Text(stringRes(if (short) "remove_photo_data_short" else "remove_photo_data_desc"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = friends::setRemovePhotoData)
    }
}
