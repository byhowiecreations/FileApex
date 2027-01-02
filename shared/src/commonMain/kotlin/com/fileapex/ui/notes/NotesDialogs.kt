package com.fileapex.ui.notes

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fileapex.data.bulletin.BulletinRemoteFilePurgeHandler
import com.fileapex.data.bulletin.BulletinFileSets
import com.fileapex.data.bulletin.BulletinRemoteFilePurgeCoordinator
import com.fileapex.data.bulletin.deleteQuestion
import com.fileapex.data.bulletin.deleteTitle
import com.fileapex.data.bulletin.hasBulletinBinaryAttachment
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes

@Composable
internal fun NotesScope.NotesAttachDialogs() {
    with(frame) { with(live) {
        if (showNotesPermissionPrompt) {
            AlertDialog(
                onDismissRequest = {
                    FileApexServices.settings.notifications.setNotesEnabled(false)
                    FileApexServices.settings.notifications.setNotesPromptShown(true)
                    val text = pendingNoteToSend
                    pendingNoteToSend = null
                    showNotesPermissionPrompt = false
                    flushPendingSend(text)
                },
                title = { Text(stringRes("enable_note_notifications")) },
                text = { Text(stringRes("note_notifications_prompt")) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            FileApexServices.settings.notifications.setNotesEnabled(true)
                            FileApexServices.settings.notifications.setNotesPromptShown(true)
                            val text = pendingNoteToSend
                            pendingNoteToSend = null
                            showNotesPermissionPrompt = false
                            flushPendingSend(text)
                        }
                    ) {
                        Text(stringRes("enable_notifications"))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            FileApexServices.settings.notifications.setNotesEnabled(false)
                            FileApexServices.settings.notifications.setNotesPromptShown(true)
                            val text = pendingNoteToSend
                            pendingNoteToSend = null
                            showNotesPermissionPrompt = false
                            flushPendingSend(text)
                        }
                    ) {
                        Text(stringRes("not_now"))
                    }
                }
            )
        }

        attachError?.let { message ->
            AlertDialog(
                onDismissRequest = { attachError = null },
                title = { Text(stringRes("attachment")) },
                text = { Text(message) },
                confirmButton = {
                    TextButton(onClick = { attachError = null }) { Text(stringRes("ok")) }
                }
            )
        }

    } }
}

@Composable
internal fun NotesScope.NotesDeleteDialogs() {
    val notesSnackbar = LocalNotesSnackbar.current
    with(frame) { with(live) {
        val targetToDelete = noteToDelete
        if (targetToDelete != null) {
            AlertDialog(
                onDismissRequest = { noteToDelete = null },
                title = { Text(targetToDelete.deleteTitle()) },
                text = {
                    Text(targetToDelete.deleteQuestion())
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = targetToDelete
                            noteToDelete = null
                            if (target.attachmentPinned) {
                                notesSnackbar.say(AppI18n.t("note_locked_unlock_first"))
                                return@TextButton
                            }
                            if (target.hasBulletinBinaryAttachment()) {
                                pendingRemotePurgeDelete = target
                            } else {
                                viewModel.deleteNoteFromAllDevices(target.noteId)
                            }
                        }
                    ) {
                        Text(stringRes("all_devices_title"), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = {
                                val target = targetToDelete
                                noteToDelete = null
                                if (target.attachmentPinned) {
                                    notesSnackbar.say(AppI18n.t("note_locked_unlock_first"))
                                    return@TextButton
                                }
                                viewModel.deleteNoteLocally(target.noteId)
                            }
                        ) {
                            Text(stringRes("this_device_only"))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        TextButton(onClick = { noteToDelete = null }) {
                            Text(stringRes("cancel"))
                        }
                    }
                }
            )
        }

        val remotePurgeDeleteTarget = pendingRemotePurgeDelete
        if (remotePurgeDeleteTarget != null) {
            AlertDialog(
                onDismissRequest = { pendingRemotePurgeDelete = null },
                title = { Text(stringRes("remove_from_remote")) },
                text = {
                    Text(stringRes(if (remotePurgeDeleteTarget.setFiles.isEmpty()) "also_remove_remote" else "also_remove_remote_set"))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = remotePurgeDeleteTarget
                            pendingRemotePurgeDelete = null
                            viewModel.deleteNoteFromAllDevices(
                                noteId = target.noteId,
                                remotePurge = true
                            )
                        }
                    ) {
                        Text(stringRes("remove_file"), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = {
                                val target = remotePurgeDeleteTarget
                                pendingRemotePurgeDelete = null
                                viewModel.deleteNoteFromAllDevices(
                                    noteId = target.noteId,
                                    remotePurge = false
                                )
                            }
                        ) {
                            Text(stringRes("keep_file"))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        TextButton(onClick = { pendingRemotePurgeDelete = null }) {
                            Text(stringRes("cancel"))
                        }
                    }
                }
            )
        }

        val remotePurgePrompts by BulletinRemoteFilePurgeCoordinator.pendingPrompts.collectAsState()
        if (remotePurgePrompts.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = {
                    BulletinRemoteFilePurgeHandler.resolveFirstTimePrompt(
                        deleteFiles = false
                    )
                },
                title = { Text(stringRes("remote_delete_request")) },
                text = {
                    Text(
                        remotePurgePrompts.singleOrNull()?.let { stringRes("remote_delete_prompt_body", it.fileName) }
                            ?: stringRes("remote_delete_prompt_set", BulletinFileSets.label(remotePurgePrompts.map { it.fileName }, remotePurgePrompts.size))
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            BulletinRemoteFilePurgeHandler.resolveFirstTimePrompt(
                                deleteFiles = true
                            )
                        }
                    ) {
                        Text(stringRes("delete_files"), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            BulletinRemoteFilePurgeHandler.resolveFirstTimePrompt(
                                deleteFiles = false
                            )
                        }
                    ) {
                        Text(stringRes("keep_files"))
                    }
                }
            )
        }
    } }
}
