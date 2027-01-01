package com.fileapex.ui

import com.fileapex.io.File
import com.fileapex.ui.transfer.TransferRowDensity
import com.fileapex.ui.transfer.LiveTransferRow
import com.fileapex.i18n.stringRes

import com.fileapex.i18n.AppI18n

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.settings.ShareTargetOrder
import com.fileapex.domain.share.IncomingSharePayload
import com.fileapex.domain.share.isText
import com.fileapex.friends.ui.friendShareItems
import com.fileapex.platform.DownloadsPaths
import com.fileapex.platform.FileApexBackHandler
import com.fileapex.presentation.ShareSendViewModel
import com.fileapex.util.NetworkUtils
import com.fileapex.ui.theme.fileApexChromeContentColor
import com.fileapex.ui.theme.fileApexTopAppBarColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSendScreen(
    payload: IncomingSharePayload,
    directTargetDeviceId: String? = null,
    stagingError: String? = null,
    onFinished: () -> Unit,
    viewModel: ShareSendViewModel = viewModel(
        key = "${payload.sessionId}:${directTargetDeviceId.orEmpty()}"
    ) {
        ShareSendViewModel(payload, directTargetDeviceId)
    }
) {
    val state by viewModel.uiState.collectAsState()
    val friendShare = com.fileapex.friends.ui.rememberFriendShare()

    LaunchedEffect(payload) {
        viewModel.updatePayload(payload)
    }
    LaunchedEffect(stagingError) {
        val message = stagingError?.trim().orEmpty()
        if (message.isNotEmpty()) viewModel.onStagingFailed(message)
    }

    LaunchedEffect(state.sendCompleted) {
        if (state.sendCompleted) {
            delay(600)
            onFinished()
        }
    }

    FileApexBackHandler(enabled = !state.isSending) {
        viewModel.cancelCleanup()
        onFinished()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringRes("send_with_fileapex")) },
                navigationIcon = {
                    TextButton(
                        onClick = {
                            viewModel.cancelCleanup()
                            onFinished()
                        },
                        enabled = !state.isSending
                    ) {
                        Text(stringRes("cancel"), color = fileApexChromeContentColor())
                    }
                },
                colors = fileApexTopAppBarColors()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp)
        ) {
            Text(
                text = when {
                    payload.isText -> payload.text
                    state.fileNames.size == 1 -> state.fileNames.first()
                    state.fileNames.isEmpty() -> stringRes("shared_files")
                    else -> AppI18n.plural("files_count", state.fileNames.size)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (payload.isText) 4 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis
            )
            if (state.fileNames.size > 1) {
                Text(
                    text = state.fileNames.take(4).joinToString("\n") +
                        if (state.fileNames.size > 4) "\n…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!state.filesReady && !state.isDirectSend) {
                Text(
                    text = stringRes("preparing_shared_files"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.errorMessage?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            when {
                state.isDirectSend -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        // A failed send shows its reason above; nothing is moving any more.
                        if (state.errorMessage == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (state.isSending && !state.isPreparing) {
                                LiveTransferRow(TransferRowDensity.Inline)
                            } else {
                                CircularProgressIndicator()
                            }
                            Text(
                                text = state.statusMessage ?: stringRes("sending"),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                    }
                }
                state.isPreparing -> SharePreparingContent(modifier = Modifier.weight(1f).fillMaxWidth())
                else -> {
                    Text(
                        text = stringRes("choose_destination"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    val listState = rememberLazyListState()
                    val userScrollEnabled by remember {
                        derivedStateOf {
                            listState.canScrollForward || listState.canScrollBackward
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        userScrollEnabled = userScrollEnabled
                    ) {
                        item(key = ShareTargetOrder.BULLETIN_BOARD) {
                            ShareDestinationRow(
                                title = stringRes("bulletin_board"),
                                subtitle = stringRes("post_to_bulletin_board"),
                                checked = state.bulletinSelected,
                                onToggle = viewModel::toggleBulletin
                            )
                        }
                        // Friends receive files only.
                        if (!payload.isText) friendShareItems(friendShare.friends, friendShare.selected, friendShare::toggle)
                        items(
                            items = state.options,
                            key = { it.deviceId }
                        ) { option ->
                            ShareDestinationRow(
                                title = option.deviceName,
                                subtitle = if (option.isLocal) {
                                    stringRes("save_to", DownloadsPaths.displayLabel())
                                } else {
                                    NetworkUtils.formatEndpointDisplay(option.host, option.port)
                                },
                                checked = option.deviceId in state.selectedDeviceIds,
                                onToggle = { viewModel.toggleDevice(option.deviceId) }
                            )
                        }
                    }
                }
            }

            if (state.isSending && !state.isDirectSend) {
                LiveTransferRow(TransferRowDensity.Inline, Modifier.padding(bottom = 8.dp))
            }

            SingleFileShareLinkRow(payload = payload, eligible = state.filesReady && !state.isDirectSend && com.fileapex.drop.ui.guestLinkOffered())

            com.fileapex.friends.ui.ShareSendButton(
                ready = state.filesReady && !state.isDirectSend && !state.isSending && !state.isPreparing,
                devicesSelected = state.selectedDeviceIds.isNotEmpty() || state.bulletinSelected,
                share = friendShare,
                files = { payload.files.map { File(it.absolutePath) } },
                sendToDevices = viewModel::send,
                finishWithoutDevices = { viewModel.cancelCleanup(); onFinished() }
            )
        }
    }
}

@Composable
private fun ShareDestinationRow(title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SharePreparingContent(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text(
                text = stringRes("loading_devices"),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
private fun SingleFileShareLinkRow(payload: IncomingSharePayload, eligible: Boolean) {
    val singleShareFile = if (eligible && payload.files.size == 1) {
        File(payload.files[0].absolutePath)
    } else {
        null
    } ?: return
    var shareLinkTarget by remember { mutableStateOf<File?>(null) }
    KeptWhile("link-dialog", shareLinkTarget) {
        shareLinkTarget?.let { targetFile ->
            com.fileapex.drop.ui.GuestDropDialog(
                file = targetFile,
                onDismiss = { shareLinkTarget = null }
            )
        }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clickable { shareLinkTarget = singleShareFile }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringRes("share_link_title"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringRes("share_link_solo_sub"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
