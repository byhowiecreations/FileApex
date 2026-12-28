package com.fileapex.platform

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal data class NoteReply(val noteId: String, val text: String)

/** Text typed or spoken into Reply on a Bulletin Board notification, on this phone or on a watch that mirrors it. */
class NoteReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val reply = intent?.let(::noteReplyFrom) ?: return
        val appContext = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                postNoteReply(appContext, reply) { text ->
                    check(FileApexAndroidBootstrap.ensureInitialized(appContext)) { "storage is locked" }
                    FileApexServices.noteRepository.sendNote(content = text)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

internal fun noteReplyFrom(intent: Intent): NoteReply? {
    val noteId = intent.getStringExtra(EXTRA_REPLY_NOTE_ID)?.takeIf { it.isNotBlank() } ?: return null
    val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY_TEXT) ?: return null
    return NoteReply(noteId, text.toString().trim())
}

internal suspend fun postNoteReply(context: Context, reply: NoteReply, post: suspend (String) -> Unit) {
    if (reply.text.isEmpty()) {
        showNoteNotificationAgain(context, reply.noteId)
        return
    }
    cancellableCatching("NoteReplyReceiver post") { post(reply.text) }
        .onSuccess { showNoteNotificationAgain(context, reply.noteId, sentText = reply.text) }
        .onFailure {
            showNoteNotificationAgain(context, reply.noteId)
            BriefToast.show(AppI18n.t("could_not_post_bulletin"))
        }
}

/** The data keeps two posts with the same id hash apart, because extras do not count when intents are compared. */
internal fun noteReplyIntent(context: Context, noteId: String): Intent =
    Intent(context, NoteReplyReceiver::class.java)
        .setData(Uri.Builder().scheme("fileapex-action").authority("note-reply").appendPath(noteId).build())
        .putExtra(EXTRA_REPLY_NOTE_ID, noteId)

internal fun noteReplyAction(context: Context, noteId: String): NotificationCompat.Action {
    val label = AppI18n.t("notif_reply_hint")
    // The system writes the text into this intent, so it has to be mutable. It names its receiver, which keeps it safe.
    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    val pending = PendingIntent.getBroadcast(
        context, 0, noteReplyIntent(context, noteId), PendingIntent.FLAG_UPDATE_CURRENT or mutable
    )
    return NotificationCompat.Action.Builder(0, label, pending)
        .addRemoteInput(RemoteInput.Builder(KEY_REPLY_TEXT).setLabel(label).build())
        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
        .setShowsUserInterface(false)
        .build()
}

/**
 * Android shows a reply as being sent until the notification is posted again. Since Android 15 it also refuses every
 * cancel until then, so an answered notification stays and shows what was sent.
 */
private fun showNoteNotificationAgain(context: Context, noteId: String, sentText: String? = null) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val shown = manager.activeNotifications.orEmpty()
        .firstOrNull { noteIdOf(it.notification) == noteId } ?: return
    val sentBefore = shown.notification.extras.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY).orEmpty()
    val again = NotificationCompat.Builder(context, shown.notification)
        .setOnlyAlertOnce(true)
        .setRemoteInputHistory((listOfNotNull(sentText) + sentBefore).toTypedArray())
        .build()
    cancellableCatching("NoteReplyReceiver show again") { manager.notify(shown.tag, shown.id, again) }
}

private const val KEY_REPLY_TEXT = "fileapex.replyText"
private const val EXTRA_REPLY_NOTE_ID = "fileapex.replyNoteId"
