package com.fileapex.watch

import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.WearableRemoteInputExtender
import androidx.wear.tiles.TileService
import com.fileapex.wear.link.WatchDevice
import com.fileapex.wear.link.WearLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.random.Random

class WatchViewModel(application: android.app.Application) : AndroidViewModel(application) {
    val model = WatchBoardModel(
        phone = PairedPhone(application),
        newId = { "${WearLink.POST_ID_PREFIX}${System.currentTimeMillis()}-${Random.nextInt(1000, 10_000)}" },
        watchName = { watchName(application) }
    )

    fun refresh() = viewModelScope.launch {
        model.refresh()
        // The posts count as read now.
        TileService.getUpdater(getApplication()).requestUpdate(BoardTileService::class.java)
    }

    fun send(text: String) = viewModelScope.launch {
        if (model.send(text)) posted()
    }

    fun retry() = viewModelScope.launch {
        if (model.retry()) posted()
    }

    private suspend fun posted() {
        say(R.string.posted)
        model.refresh()
    }

    fun check(postId: String, itemId: String, done: Boolean) = viewModelScope.launch {
        if (!model.check(postId, itemId, done)) say(R.string.not_saved)
    }

    fun ring(device: WatchDevice) = viewModelScope.launch {
        say(if (model.ring(device.id)) R.string.ringing else R.string.ring_failed, device.name)
    }

    private fun say(text: Int, vararg values: Any) =
        Toast.makeText(getApplication(), getApplication<android.app.Application>().getString(text, *values), Toast.LENGTH_SHORT).show()
}

internal data class NoteInputPolicy(val emojisAllowed: Boolean, val inputActionType: Int)

internal fun noteInputPolicy(): NoteInputPolicy =
    NoteInputPolicy(emojisAllowed = false, inputActionType = EditorInfo.IME_ACTION_SEND)

internal fun shouldFinishAfterNoteResult(launchedFromShortcut: Boolean, submittedText: String?): Boolean =
    launchedFromShortcut && submittedText.isNullOrBlank()

class MainActivity : ComponentActivity() {
    private val watch: WatchViewModel by viewModels()
    private var launchedFromShortcut = false

    private val noteInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(KEY_NOTE)?.toString()
        val fromShortcut = launchedFromShortcut
        launchedFromShortcut = false
        if (!text.isNullOrBlank()) {
            watch.send(text)
        } else if (shouldFinishAfterNoteResult(fromShortcut, text)) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WatchApp(watch, onNewNote = { askForNote(fromShortcut = false) }) }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        watch.refresh()
        lifecycleScope.launch(Dispatchers.IO) { BatteryLook.take(applicationContext) }
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_NEW_NOTE, false) == true) {
            askForNote(fromShortcut = intent.getBooleanExtra(EXTRA_FROM_SHORTCUT, false))
        }
    }

    /** The watch's own screen for speaking or typing. */
    private fun askForNote(fromShortcut: Boolean) {
        launchedFromShortcut = fromShortcut
        val policy = noteInputPolicy()
        val remoteInput = WearableRemoteInputExtender(
            RemoteInput.Builder(KEY_NOTE).setLabel(getString(R.string.note_hint))
        )
            .setEmojisAllowed(policy.emojisAllowed)
            .setInputActionType(policy.inputActionType)
            .get()
            .build()
        val request = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putTitleExtra(request, getString(R.string.new_note))
        RemoteInputIntentHelper.putRemoteInputsExtra(request, listOf(remoteInput))
        noteInput.launch(request)
    }

    companion object {
        const val EXTRA_NEW_NOTE = "com.fileapex.watch.NEW_NOTE"
        const val EXTRA_FROM_SHORTCUT = "com.fileapex.watch.FROM_SHORTCUT"
        private const val KEY_NOTE = "note"
    }
}
