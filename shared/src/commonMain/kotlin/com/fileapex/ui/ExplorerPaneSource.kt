package com.fileapex.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import com.fileapex.ui.theme.KineticStyleLook
import com.fileapex.ui.theme.themedMenuShape
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow

@Composable
fun PaneSourceLabel(text: String) {
    val color = paneSourceColor()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun paneSourceColor() = if (
    LocalAppTheme.current.traits.orbitalHome &&
    LocalKineticStyle.current == KineticStyle.JADED_STEEL
) {
    KineticStyleLook.ink
} else {
    MaterialTheme.colorScheme.onSurface
}

@Composable
fun SecondarySourcePicker(
    secondaryTarget: BrowseTarget?,
    readyDevices: List<DeviceListRow>,
    onSelectLocal: () -> Unit,
    onSelectDevice: (String) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val shape = themedMenuShape()
    var open by remember { mutableStateOf(false) }
    val labelColor = paneSourceColor()
    val label = when (secondaryTarget) {
        is BrowseTarget.Remote -> secondaryTarget.displayName
        else -> stringRes("pane_local")
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .clip(shape)
                .clickable { open = true }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = labelColor,
                modifier = Modifier.size(18.dp),
            )
        }
        Box(modifier = Modifier.align(Alignment.CenterEnd)) { trailing() }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = shape) {
            DropdownMenuItem(
                text = { Text(stringRes("pane_local")) },
                onClick = {
                    open = false
                    onSelectLocal()
                }
            )
            readyDevices.forEach { device ->
                DropdownMenuItem(
                    text = { Text(device.deviceName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onSelectDevice(device.deviceId)
                    }
                )
            }
        }
    }
}
