package com.fileapex.friends.ui

import com.fileapex.platform.formatDecimal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.motion.MotionKind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fileapex.di.FileApexServices
import com.fileapex.friends.FriendsHub
import com.fileapex.i18n.formatLocalizedDateTime
import com.fileapex.i18n.stringRes
import com.fileapex.util.TimeUtils

/** Placed once at the app root. Shows the explanation, the Friends panel and Accept prompts. */
@Composable
fun FriendsHost() {
    val stage by FriendsUi.stage.collectAsState()
    val offers by FriendsHub.pendingOffers.collectAsState()
    var joinedName by remember { mutableStateOf<String?>(null) }
    var addedName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { FriendsHub.joined.collect { joinedName = it } }
    LaunchedEffect(Unit) { FriendsHub.added.collect { addedName = it } }

    when (stage) {
        FriendsUi.Stage.Intro -> AlertDialog(
            onDismissRequest = { FriendsUi.stage.value = FriendsUi.Stage.Closed },
            title = { Text(stringRes("friends_intro_title")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringRes("friends_intro_body")) } },
            confirmButton = { Button(onClick = { FileApexServices.settings.friends.setIntroSeen(true); FriendsUi.stage.value = FriendsUi.Stage.Panel }) { Text(stringRes("friends_continue")) } },
            dismissButton = { TextButton(onClick = { FriendsUi.stage.value = FriendsUi.Stage.Closed }) { Text(stringRes("cancel")) } }
        )
        FriendsUi.Stage.Panel -> Dialog(
            onDismissRequest = { FriendsUi.stage.value = FriendsUi.Stage.Closed },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            // The window stays full screen and never changes size: a size animation inside a wrap-content dialog resizes the window every frame and MagicOS takes seconds to follow. Only the panel inside animates.
            var shown by remember { mutableStateOf(false) }
            val reduced = LocalReducedMotion.current
            LaunchedEffect(Unit) { shown = true }
            Box(
                Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { FriendsUi.stage.value = FriendsUi.Stage.Closed },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(shown, enter = FileApexMotion.fadeInSpec(reduced) + scaleIn(FileApexMotion.enter(MotionKind.Scale, reduced), initialScale = 0.92f)) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp)
                            .animateContentSize(FileApexMotion.enter(MotionKind.Move, reduced))
                            .onGloballyPositioned { FriendsUi.panelBounds = it.boundsInRoot() }
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    ) { FriendsPanel(onClose = { FriendsUi.stage.value = FriendsUi.Stage.Closed }) }
                }
            }
        }
        FriendsUi.Stage.Closed -> Unit
    }

    offers.firstOrNull()?.let { offer ->
        var always by remember(offer.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringRes("friends_offer_title", offer.friendLabel)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringRes("friends_offer_from", offer.friendLabel))
                    Text(if (offer.fileCount > 1) offer.fileName else stringRes("friends_offer_file", offer.fileName))
                    Text(stringRes("friends_offer_size", formatSize(offer.sizeBytes)))
                    if (offer.fileCount == 1) Text(stringRes("friends_offer_type", fileTypeLabel(offer.fileName)))
                    if (offer.offeredAtMs > 0L) Text(stringRes("friends_offer_time", formatLocalizedDateTime(offer.offeredAtMs, TimeUtils.DEFAULT_ZONE_ID)))
                    Spacer(Modifier.height(4.dp))
                    Text(stringRes("friends_offer_note"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { always = !always }) {
                        Checkbox(checked = always, onCheckedChange = { always = it })
                        Text(stringRes("friends_offer_always"))
                    }
                }
            },
            confirmButton = { Button(onClick = { FriendsHub.decide(offer.id, true, always) }) { Text(stringRes("friends_accept")) } },
            dismissButton = { TextButton(onClick = { FriendsHub.decide(offer.id, false) }) { Text(stringRes("friends_decline")) } }
        )
    }
    FriendReceivedHost()
    FriendTransfersPanel()
    addedName?.let { name ->
        AlertDialog(
            onDismissRequest = { addedName = null },
            title = { Text(stringRes("friends_added", name)) },
            confirmButton = { TextButton(onClick = { addedName = null }) { Text(stringRes("ok")) } }
        )
    }
    joinedName?.let { name ->
        AlertDialog(
            onDismissRequest = { joinedName = null },
            title = { Text(stringRes("friends_joined", name)) },
            confirmButton = { TextButton(onClick = { joinedName = null }) { Text(stringRes("ok")) } }
        )
    }
}


private fun fileTypeLabel(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    val mime = com.fileapex.platform.guessContentTypeFromName(name)
    return when {
        mime != null && ext.isNotEmpty() -> "$mime (.$ext)"
        mime != null -> mime
        ext.isNotEmpty() -> ".$ext"
        else -> "-"
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> formatDecimal(bytes / (1024.0 * 1024 * 1024), 1) + " GB"
    bytes >= 1L shl 20 -> formatDecimal(bytes / (1024.0 * 1024), 1) + " MB"
    bytes >= 1L shl 10 -> formatDecimal(bytes / 1024.0, 0) + " KB"
    else -> "$bytes B"
}
