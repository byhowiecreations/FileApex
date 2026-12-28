package com.fileapex.platform

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.settings.initAndroidAppSettings
import com.fileapex.friends.FriendsNotifierIntentTest
import com.fileapex.i18n.AppI18n
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FriendsNotifierIntentTest.NotificationBitmaps::class, NoteReplyTest.AndroidNotificationRules::class])
class NoteReplyTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val manager = application.getSystemService(NotificationManager::class.java)
    private val posted = mutableListOf<String>()

    @Before
    fun giveThePlatformItsContext() {
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Shadows.shadowOf(manager).setNotificationsEnabled(true)
        initAndroidAppSettings(application)
        initAndroidNoteReceiveNotifier(application)
    }

    private fun shown(noteId: String = "note-1", critical: Boolean = false): Notification {
        notifyNoteReceived("Mac", "Need milk?", noteId, critical)
        return manager.activeNotifications.single().notification
    }

    private fun replyAction(notification: Notification): Notification.Action =
        notification.actions.single { !it.remoteInputs.isNullOrEmpty() }

    private fun answered(notification: Notification, text: String): Intent {
        val action = replyAction(notification)
        val intent = Intent(Shadows.shadowOf(action.actionIntent).savedIntent)
        val results = Bundle().apply { putCharSequence(action.remoteInputs.single().resultKey, text) }
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(action.remoteInputs.single().resultKey).build()), intent, results
        )
        return intent
    }

    @Test
    fun aPostCanBeAnsweredFromItsNotification() {
        val action = replyAction(shown())
        assertEquals(AppI18n.t("notif_reply_hint"), action.title.toString())
        assertEquals(Notification.Action.SEMANTIC_ACTION_REPLY, action.semanticAction)
        assertTrue("typed or spoken text is accepted", action.remoteInputs.single().allowFreeFormInput)
        val pending = Shadows.shadowOf(action.actionIntent)
        assertTrue(pending.isBroadcast)
        assertEquals(NoteReplyReceiver::class.java.name, pending.savedIntent.component?.className)
        assertTrue("the system must be able to add the text", pending.flags and PendingIntent.FLAG_MUTABLE != 0)
    }

    @Test
    fun aBatteryPostCanBeAnsweredToo() {
        assertNotNull(replyAction(shown(critical = true)))
    }

    @Test
    fun openIsStillThere() {
        assertTrue(shown().actions.any { it.title.toString() == AppI18n.t("open") })
    }

    private fun repliesShown(): List<String> =
        manager.activeNotifications.single().notification.extras
            .getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY).orEmpty().map { it.toString() }

    @Test
    fun theReplyIsPostedOnceAndShownInTheNotification() = runBlocking {
        val reply = requireNotNull(noteReplyFrom(answered(shown(), "  yes, two  ")))
        assertEquals("note-1", reply.noteId)
        postNoteReply(application, reply) { posted += it }
        assertEquals(listOf("yes, two"), posted)
        assertEquals(listOf("yes, two"), repliesShown())
        val kept = manager.activeNotifications.single().notification
        assertTrue("shown again without a sound", kept.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals("Need milk?", kept.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun aSecondReplyIsShownAboveTheFirst() = runBlocking {
        val first = requireNotNull(noteReplyFrom(answered(shown(), "yes")))
        postNoteReply(application, first) { posted += it }
        val second = requireNotNull(noteReplyFrom(answered(manager.activeNotifications.single().notification, "two")))
        postNoteReply(application, second) { posted += it }
        assertEquals(listOf("yes", "two"), posted)
        assertEquals(listOf("two", "yes"), repliesShown())
    }

    @Test
    @Config(sdk = [35])
    fun aPostDeletedElsewhereTakesItsAnsweredNotificationAlong() = runBlocking {
        val notification = shown()
        val reply = requireNotNull(noteReplyFrom(answered(notification, "yes")))
        val shownNow = manager.activeNotifications.single()
        notification.flags = notification.flags or HELD_AFTER_REPLY
        manager.notify(shownNow.tag, shownNow.id, notification)
        postNoteReply(application, reply) { }
        retractNoteNotification("note-1")
        assertTrue(manager.activeNotifications.isEmpty())
    }

    /** Since Android 15 the system marks an answered notification and refuses cancel until the app posts it again. */
    @Implements(NotificationManager::class)
    class AndroidNotificationRules : ShadowNotificationManager() {
        @Implementation
        override fun cancel(tag: String?, id: Int) {
            val held = (getNotification(tag, id)?.flags ?: 0) and HELD_AFTER_REPLY != 0
            if (!held) super.cancel(tag, id)
        }
    }

    @Test
    fun anEmptyReplyPostsNothingAndKeepsTheNotification() = runBlocking {
        val reply = requireNotNull(noteReplyFrom(answered(shown(), "   ")))
        postNoteReply(application, reply) { posted += it }
        assertTrue(posted.isEmpty())
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test
    fun aReplyThatCouldNotBePostedKeepsTheNotificationSoItCanBeSentAgain() = runBlocking {
        val reply = requireNotNull(noteReplyFrom(answered(shown(), "yes")))
        postNoteReply(application, reply) { error("no database") }
        val kept = manager.activeNotifications.single().notification
        assertNotNull(replyAction(kept))
        assertTrue("it must not look sent", repliesShown().isEmpty())
        assertTrue("shown again without a sound", kept.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    @Test
    fun anotherIntentIsNotAReply() {
        assertEquals(null, noteReplyFrom(Intent(application, NoteReplyReceiver::class.java)))
    }

    @Test
    fun postsWithTheSameHashKeepTheirOwnReply() {
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertFalse(noteReplyIntent(application, "Aa").filterEquals(noteReplyIntent(application, "BB")))
    }

    @Test
    fun theReceiverIsDeclaredAndClosedToOtherApps() {
        val manifest = java.io.File("../composeApp/src/androidMain/AndroidManifest.xml").readText()
        val entry = Regex("<receiver[^>]*NoteReplyReceiver[^>]*>").find(manifest)?.value
        assertNotNull(entry)
        assertTrue(entry!!.contains("android:exported=\"false\""))
    }
}

/** Notification.FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY, which the SDK hides. */
private const val HELD_AFTER_REPLY = 0x00010000
