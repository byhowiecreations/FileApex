package com.fileapex.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.settings.KineticStyle
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.settings.LocalKineticStyle
import com.fileapex.data.settings.traits
import com.fileapex.friends.FriendsHub
import com.fileapex.friends.ui.FriendSendSession
import com.fileapex.friends.ui.FriendSendTarget
import com.fileapex.friends.ui.friendFiles
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.ExplorerViewModel
import com.fileapex.ui.explorer.ExplorerEffects
import com.fileapex.ui.explorer.ExplorerInputs
import com.fileapex.ui.explorer.ExplorerProvidedContent
import com.fileapex.ui.explorer.rememberExplorerScope
import com.fileapex.ui.theme.KineticStyleLook
import com.fileapex.ui.theme.isFileApexCleanCurved

class ExplorerHeaderCommands(
    val onSelect: () -> Unit,
    val onPaste: (() -> Unit)?,
    val onOpenTools: (() -> Unit)? = null,
    val onOpenFavorites: (() -> Unit)? = null,
    val isSelectionMode: Boolean = false,
    val selectedCount: Int = 0,
    val onCancelSelection: (() -> Unit)? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileExplorerScreen(
    target: BrowseTarget,
    onBack: () -> Unit,
    /**
     * Optional TopAppBar title override (e.g. "Local Files" in wide list-detail).
     * Compact full-screen explorer keeps [ExplorerUiState.deviceTitle] when null.
     */
    titleOverride: String? = null,
    embeddedInCompactShell: Boolean = false,
    onOpenTransferQueue: () -> Unit = {},
    onRegisterRefresh: (((isRefreshing: Boolean, doRefresh: () -> Unit) -> Unit))? = null,
    onRegisterHeaderCommands: ((ExplorerHeaderCommands?) -> Unit)? = null,
    onExitApp: (() -> Unit)? = null,
    paneId: ExplorerPaneId = ExplorerPaneId.Primary,
    hostSplit: Boolean = true,
    layoutExpanded: Boolean = false,
    paneLabel: String? = null,
    secondaryTarget: BrowseTarget? = null,
    readyDevices: List<com.fileapex.presentation.DeviceListRow> = emptyList(),
    onSelectSecondaryLocal: () -> Unit = {},
    onSelectSecondaryDevice: (String) -> Unit = {},
    viewModelKey: String = target.deviceId,
    showTopBar: Boolean = true,
    filterBarLeading: (@Composable (modifier: Modifier, compact: Boolean) -> Unit)? = null,
    onDropBoxFiles: ((List<String>) -> Unit)? = null,
    onPickFiles: ((List<String>) -> Unit)? = null,
    onSwitchPrimaryPeer: (() -> Unit)? = null,
    viewModel: ExplorerViewModel = viewModel(key = viewModelKey) { ExplorerViewModel(target) }
) {
    // A friend's Send shows this device's files here; the first screen for them claims the request and becomes a picker.
    val sendRequest by FriendSendSession.pending.collectAsState()
    var friendSend by rememberKept("$viewModelKey-friend-send", target.deviceId) { mutableStateOf<FriendSendTarget?>(null) }
    val canPick = target is BrowseTarget.Local && onPickFiles == null && viewModelKey == target.deviceId
    LaunchedEffect(sendRequest, canPick) {
        val request = sendRequest
        if (canPick && request != null) {
            println("FriendsSend: a file screen (${viewModelKey.take(12)}) took the friend send request")
            friendSend = request
            FriendSendSession.clear()
        }
    }
    val picking = friendSend
    val expandDesktopWindow = com.fileapex.ui.explorer.ExplorerWindowExpansionPolicy.shouldExpandDesktopWindow(
        isPicker = onPickFiles != null || picking != null
    )
    DisposableEffect(expandDesktopWindow) {
        if (expandDesktopWindow) {
            FileManagerPresence.enter()
            onDispose { FileManagerPresence.leave() }
        } else {
            onDispose {}
        }
    }
    CompositionLocalProvider(LocalKeptState provides rememberKept("explorer-$viewModelKey", target.deviceId) { KeptState() }) {
        val explorer = rememberExplorerScope(
            ExplorerInputs(
                target = target,
                onBack = onBack,
                titleOverride = picking?.let { "${stringRes("friends_send_file")}: ${it.name}" } ?: titleOverride,
                embeddedInCompactShell = embeddedInCompactShell,
                onOpenTransferQueue = onOpenTransferQueue,
                onRegisterRefresh = onRegisterRefresh,
                onRegisterHeaderCommands = onRegisterHeaderCommands,
                onExitApp = onExitApp,
                paneId = paneId,
                hostSplit = hostSplit && picking == null,
                layoutExpanded = layoutExpanded,
                paneLabel = paneLabel,
                secondaryTarget = secondaryTarget,
                readyDevices = readyDevices,
                onSelectSecondaryLocal = onSelectSecondaryLocal,
                onSelectSecondaryDevice = onSelectSecondaryDevice,
                viewModelKey = if (picking != null) "friend-file-pick" else viewModelKey,
                showTopBar = showTopBar,
                filterBarLeading = filterBarLeading,
                onDropBoxFiles = onDropBoxFiles,
                onPickFiles = if (picking == null) onPickFiles else { paths ->
                    FriendsHub.queueSend(picking.key, paths)
                    friendSend = null
                    onBack()
                },
                onSwitchPrimaryPeer = onSwitchPrimaryPeer,
                viewModel = if (picking != null) viewModel(key = "friend-file-pick") { ExplorerViewModel(target) } else viewModel
            )
        )
        explorer.ExplorerEffects()
        explorer.ExplorerProvidedContent()
    }
}


@Composable
internal fun ExplorerNavigationAction(
    state: ExplorerUiState,
    embeddedInCompactShell: Boolean,
    onNavigate: () -> Unit,
    onBack: () -> Unit
) {
    val jadedOrbital = LocalAppTheme.current.traits.orbitalHome &&
        LocalKineticStyle.current == KineticStyle.JADED_STEEL
    val label = when {
        state.isSelectionMode -> stringRes("cancel")
        state.canNavigateUp -> stringRes("up")
        embeddedInCompactShell -> null
        else -> null
    }
    if (label != null) {
        TextButton(onClick = onNavigate, modifier = Modifier.height(40.dp)) {
            Text(
                label,
                color = if (jadedOrbital) KineticStyleLook.steel else if (embeddedInCompactShell && isFileApexCleanCurved()) Color.White else Color.Unspecified
            )
        }
    }
}

internal const val LOCAL_SECONDARY_VM_KEY = "explorer-local-secondary"

/** Takes the same room in both states, so nothing moves under the finger that makes a pane active. */
internal fun Modifier.activePaneGlow(active: Boolean, color: Color): Modifier {
    val shape = RoundedCornerShape(12.dp)
    return this
        .padding(3.dp)
        .shadow(
            elevation = if (active) 8.dp else 0.dp,
            shape = shape,
            clip = false,
            ambientColor = color.copy(alpha = 0.5f),
            spotColor = color.copy(alpha = 0.35f),
        )
        .border(1.5.dp, if (active) color.copy(alpha = 0.9f) else Color.Transparent, shape)
}
