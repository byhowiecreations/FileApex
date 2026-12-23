package com.fileapex.ui.adaptive.simple

import com.fileapex.platform.LocalFileDetails
import com.fileapex.platform.readLocalFileDetails
import com.fileapex.ui.explorer.ExplorerItemLabels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fileapex.di.FileApexServices
import com.fileapex.domain.preview.RemoteThumbnailPolicy
import com.fileapex.drop.ui.GuestDropDialog
import com.fileapex.drop.ui.guestLinkOffered
import com.fileapex.i18n.stringRes
import com.fileapex.platform.PlatformClipboard
import com.fileapex.platform.decodeImageBytes
import com.fileapex.platform.decodeThumbnailBitmap
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.DeviceListRow
import com.fileapex.ui.formatBytes
import com.fileapex.util.cancellableCatching
import com.fileapex.util.sha256HexFileStreaming
import com.fileapex.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

@Composable
internal fun SimpleFileInspectorPanel(
    inspected: SimpleInspectedFile,
    activeDevice: DeviceListRow?,
    onClose: () -> Unit,
    onSendToActive: () -> Unit,
    onSendToPeer: () -> Unit,
    onCopiedSha256: () -> Unit,
    modifier: Modifier = Modifier
) {
    val item = inspected.item
    val isRemote = inspected.isRemote
    val showSha = SimpleFileInspectorPolicy.showSha256(isRemote = isRemote, isDirectory = item.isDirectory)
    val showShareLink = SimpleFileInspectorPolicy.showShareLink(
        isRemote = isRemote,
        isDirectory = item.isDirectory,
        guestLinkAvailable = guestLinkOffered()
    )

    var bytesRead by remember(item.absolutePath, isRemote) { mutableLongStateOf(0L) }
    var sha256 by remember(item.absolutePath, isRemote) { mutableStateOf<String?>(null) }
    var shaFailed by remember(item.absolutePath, isRemote) { mutableStateOf(false) }
    var shareLinkOpen by remember { mutableStateOf(false) }
    var thumbnail by remember(item.absolutePath, isRemote) { mutableStateOf<ImageBitmap?>(null) }
    var details by remember(item.absolutePath, isRemote) { mutableStateOf<LocalFileDetails?>(null) }
    if (!isRemote) {
        LaunchedEffect(item.absolutePath) {
            details = withContext(Dispatchers.IO) {
                cancellableCatching("SimpleFileInspectorPanel details") { readLocalFileDetails(item.absolutePath) }.getOrNull()
            }
        }
    }

    if (showSha) {
        LaunchedEffect(item.absolutePath) {
            sha256 = null
            shaFailed = false
            bytesRead = 0L
            try {
                sha256 = withContext(Dispatchers.IO) {
                    sha256HexFileStreaming(item.absolutePath) { bytesRead = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("SimpleFileInspectorPanel: sha256 failed - ${e::class.simpleName}")
                shaFailed = true
            }
        }
    }

    LaunchedEffect(item.absolutePath, isRemote, inspected.target) {
        thumbnail = null
        if (RemoteThumbnailPolicy.kindOf(item) == null) return@LaunchedEffect
        thumbnail = if (isRemote) {
            val remote = inspected.target as? BrowseTarget.Remote ?: return@LaunchedEffect
            val bytes = withContext(Dispatchers.IO) {
                cancellableCatching("SimpleFileInspectorPanel remote thumb") {
                    FileApexServices.client.downloads.fetchRemoteThumbnailBytes(
                        host = remote.host,
                        port = remote.port,
                        remotePath = item.absolutePath,
                        maxEdge = RemoteThumbnailPolicy.DEFAULT_EDGE
                    )
                }.getOrNull()
            } ?: return@LaunchedEffect
            withContext(Dispatchers.Default) {
                decodeImageBytes(bytes, maxEdge = RemoteThumbnailPolicy.DEFAULT_EDGE)
            }
        } else {
            val mime = RemoteThumbnailPolicy.inferMimeType(item.name, item.mimeType)
            withContext(Dispatchers.IO) {
                cancellableCatching("SimpleFileInspectorPanel local thumb") {
                    decodeThumbnailBitmap(item.absolutePath, mime, RemoteThumbnailPolicy.DEFAULT_EDGE)
                }.getOrNull()
            }
        }
    }

    if (shareLinkOpen) {
        GuestDropDialog(File(item.absolutePath), onDismiss = { shareLinkOpen = false })
    }

    val folderWord = stringRes("folder")
    val fileWord = stringRes("file")
    val typeSummary = remember(item, folderWord, fileWord) {
        val ext = item.name.substringAfterLast('.', "").uppercase()
        val kind = when {
            item.isDirectory -> folderWord
            ext.isNotBlank() -> ext
            item.mimeType.isNotBlank() -> item.mimeType
            else -> fileWord
        }
        if (item.isDirectory) kind else "$kind · ${formatBytes(item.sizeBytes)}"
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(SimpleModernPalette.BackgroundDark.copy(alpha = 0.96f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringRes("item_inspector").uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                color = SimpleModernPalette.TextSecondary
            )
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringRes("close"),
                    tint = SimpleModernPalette.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = SimpleModernPalette.CardSurface,
                border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = SimpleModernPalette.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = (listOf(typeSummary) + ExplorerItemLabels.detailLines(details, item.lastModified)).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        color = SimpleModernPalette.TextSecondary
                    )
                }
            }

            FileInspectorActionButtons(
                item = item,
                activeDevice = activeDevice,
                showShareLink = showShareLink,
                onSendToActive = onSendToActive,
                onSendToPeer = onSendToPeer,
                onShareLink = { shareLinkOpen = true }
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringRes("file_path_label"),
                    style = MaterialTheme.typography.labelMedium,
                    color = SimpleModernPalette.TextSecondary
                )
                SelectionContainer {
                    Text(
                        text = item.absolutePath,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = SimpleModernPalette.TextPrimary
                    )
                }
            }

            if (showSha) {
                FileInspectorSha256Section(
                    totalBytes = item.sizeBytes,
                    bytesRead = bytesRead,
                    sha256 = sha256,
                    shaFailed = shaFailed,
                    onCopiedSha256 = onCopiedSha256
                )
            }

            thumbnail?.let { bmp ->
                FileInspectorThumbnailCard(bitmap = bmp, contentDescription = item.name)
            }
        }
    }
}

@Composable
private fun FileInspectorActionButtons(
    item: com.fileapex.domain.model.RemoteFileItem,
    activeDevice: DeviceListRow?,
    showShareLink: Boolean,
    onSendToActive: () -> Unit,
    onSendToPeer: () -> Unit,
    onShareLink: () -> Unit
) {
    if (activeDevice != null) {
        Button(
            onClick = onSendToActive,
            enabled = activeDevice.online,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = SimpleModernPalette.AccentMint,
                contentColor = SimpleModernPalette.AccentOnMint
            )
        ) {
            Text(
                text = stringRes(SimpleFileInspectorPolicy.primaryActionKey(item), activeDevice.deviceName),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onSendToPeer,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
            border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder)
        ) {
            Text(stringRes("send_to_peer"), color = SimpleModernPalette.TextPrimary, maxLines = 1)
        }
        if (showShareLink) {
            OutlinedButton(
                onClick = onShareLink,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                border = BorderStroke(1.dp, SimpleModernPalette.ChromeBorder)
            ) {
                Text(stringRes("share_link_action"), color = SimpleModernPalette.TextPrimary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FileInspectorSha256Section(
    totalBytes: Long,
    bytesRead: Long,
    sha256: String?,
    shaFailed: Boolean,
    onCopiedSha256: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringRes("sha256_label"),
                style = MaterialTheme.typography.labelMedium,
                color = SimpleModernPalette.TextSecondary
            )
            if (sha256 != null) {
                Text(
                    text = stringRes("copy_sha256"),
                    style = MaterialTheme.typography.labelLarge,
                    color = SimpleModernPalette.AccentMintSoft,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            PlatformClipboard.setSystemClipboardText(sha256)
                            onCopiedSha256()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SimpleModernPalette.CardSurface,
            border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
        ) {
            Box(modifier = Modifier.padding(12.dp)) {
                when {
                    shaFailed -> Text(
                        text = stringRes("checksum_failed"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    sha256 != null -> SelectionContainer {
                        Text(
                            text = sha256,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = SimpleModernPalette.TextPrimary
                        )
                    }
                    else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringRes("checksum_calculating"),
                            style = MaterialTheme.typography.bodySmall,
                            color = SimpleModernPalette.TextSecondary
                        )
                        val fraction = if (totalBytes > 0L) {
                            (bytesRead.toFloat() / totalBytes).coerceIn(0f, 1f)
                        } else 0f
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = SimpleModernPalette.AccentMint
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileInspectorThumbnailCard(
    bitmap: ImageBitmap,
    contentDescription: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SimpleModernPalette.CardSurface,
        border = BorderStroke(1.dp, SimpleModernPalette.CardBorder)
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .padding(8.dp)
        )
    }
}
