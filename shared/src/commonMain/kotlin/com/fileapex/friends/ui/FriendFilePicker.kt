package com.fileapex.friends.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.FileExplorerScreen
import com.fileapex.ui.explorer.ModalWindowSizePolicy
import com.fileapex.io.File

/** Where a friend send picks its files: the same file screen the rest of the app uses. Several files can be ticked. */
@Composable
fun rememberFriendFilePicker(
    titleKey: String = "friends_send_file",
    viewModelKey: String = "friend-file-pick",
    onPicked: (List<File>) -> Unit
): () -> Unit {
    var open by remember { mutableStateOf(false) }
    if (open) FriendFilePickerDialog(titleKey, viewModelKey, onPick = { open = false; onPicked(it) }, onDismiss = { open = false })
    return { open = true }
}

@Composable
private fun FriendFilePickerDialog(titleKey: String, viewModelKey: String, onPick: (List<File>) -> Unit, onDismiss: () -> Unit) {
    val target = remember {
        val identity = FileApexServices.localIdentity
        BrowseTarget.Local(
            deviceId = LocalIdentity.LOCAL_DEVICE_ID,
            displayName = AppI18n.t("this_device_named", LocalDeviceNameStore.current()),
            rootPath = identity.rootPath
        )
    }
    val isDesktop = usesDesktopFileSelection()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            val bounds = ModalWindowSizePolicy.resolve(
                availableWidthDp = maxWidth.value,
                availableHeightDp = maxHeight.value,
                isDesktop = isDesktop
            )
            // The glass themes make the surface see-through, which let the device canvas show behind the file list.
            Surface(
                modifier = Modifier
                    .padding(top = bounds.topInsetDp.dp, bottom = 16.dp, start = 12.dp, end = 12.dp)
                    .width(bounds.widthDp.dp)
                    .height(bounds.heightDp.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 16.dp,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringRes(titleKey),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = stringRes("cancel"))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    FileExplorerScreen(
                        target = target,
                        onBack = onDismiss,
                        viewModelKey = viewModelKey,
                        titleOverride = stringRes(titleKey),
                        embeddedInCompactShell = false,
                        showTopBar = true,
                        hostSplit = false,
                        onPickFiles = { paths -> onPick(paths.map { File(it) }) }
                    )
                }
            }
        }
    }
}
