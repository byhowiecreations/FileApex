package com.fileapex.friends.ui

import androidx.compose.runtime.getValue
import com.fileapex.di.FileApexServices
import kotlinx.coroutines.flow.MutableStateFlow

/** What the Friends entry points toggle. Every theme's "Connect with friends" item calls [open]. */
object FriendsUi {
    enum class Stage { Closed, Intro, Panel }
    enum class Mode { List, Invite, Enter }

    /** Which step the one Friends window shows. */
    val mode = MutableStateFlow(Mode.List)

    val stage = MutableStateFlow(Stage.Closed)
    /** Window position of the open panel; a card released outside it was dropped onto home. */
    var panelBounds: androidx.compose.ui.geometry.Rect? = null
    /** An invite link that arrived by tap; the panel opens on "Enter an invite" with it filled in. */
    val incomingInvite = MutableStateFlow<String?>(null)

    /** The explanation shows the first time only; after that the entry opens the panel directly. */
    fun open() { if (incomingInvite.value == null) mode.value = Mode.List; stage.value = if (FileApexServices.settings.friends.introSeen()) Stage.Panel else Stage.Intro }

    fun openWithInvite(text: String) { incomingInvite.value = text; mode.value = Mode.Enter; open() }
}
