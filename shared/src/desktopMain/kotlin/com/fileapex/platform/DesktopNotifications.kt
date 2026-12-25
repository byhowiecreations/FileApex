package com.fileapex.platform

import com.fileapex.data.bulletin.BulletinUnreadTracker
import com.fileapex.di.FileApexServices
import com.fileapex.friends.disposeDesktopFriendsNotifications
import com.fileapex.friends.installDesktopFriendsNotifications
import com.fileapex.util.TimeUtils
import java.awt.KeyboardFocusManager
import java.beans.PropertyChangeListener
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

internal interface DesktopNotificationSink {
    /** With [keep] it stays until it is removed, where the system can do that; otherwise it goes after two minutes. */
    fun post(id: String, title: String, body: String, keep: Boolean, onOpen: () -> Unit)
    fun remove(id: String)
    fun dispose() = Unit
}

/** The one way the desktop app shows system notifications. Runs only with a window; the service without one has none. */
internal object DesktopNotifications {
    @Volatile var arrivals: DesktopArrivalNotifications? = null
        private set
    @Volatile private var sink: DesktopNotificationSink? = null
    private var scope: CoroutineScope? = null
    private val windowInFront = MutableStateFlow(false)
    private val activeWindowChanged = PropertyChangeListener { windowInFront.value = it.newValue != null }

    val canRequestPermission: Boolean get() = sink is MacNotificationSink
    fun requestPermission() { (sink as? MacNotificationSink)?.requestPermission() }
    fun isBlocked(): Boolean = (sink as? MacNotificationSink)?.isBlocked() == true

    fun install() {
        if (sink != null) return
        val created: DesktopNotificationSink = when {
            DesktopPlatformPaths.isMacOs() -> MacNotificationSink.load() ?: return
            DesktopPlatformPaths.isWindows() -> SerialDesktopNotificationSink(WindowsNotificationDelivery())
            DesktopPlatformPaths.isLinux() -> ParallelNotificationSink { LinuxNotificationDelivery() }
            else -> return
        }
        sink = created
        val focus = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        windowInFront.value = focus.activeWindow != null
        focus.addPropertyChangeListener(ACTIVE_WINDOW, activeWindowChanged)
        val running = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scope = it }
        val settings = FileApexServices.settings.notifications
        val notifications = DesktopArrivalNotifications(
            sink = created,
            inFront = { windowInFront.value },
            boardEnabled = { settings.notesEnabled.value },
            filesEnabled = { settings.fileTransferEnabled.value },
            openNote = { noteId -> DesktopOpenNoteRequest.request(noteId); showWindow() },
            openFile = { path -> SwingUtilities.invokeLater { revealInFolder(path) } },
            openApp = ::showWindow,
            schedule = { delayMs, run -> running.launch { delay(delayMs); run() } },
            now = TimeUtils::now
        )
        arrivals = notifications
        installDesktopFriendsNotifications(created, { windowInFront.value }, ::showWindow)
        running.launch { watchUnread(notifications) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun watchUnread(notifications: DesktopArrivalNotifications) {
        val unread = FileApexServices.bulletinUnread.filterNotNull().flatMapLatest(BulletinUnreadTracker::unreadIds)
        combine(unread, windowInFront) { ids, _ -> ids }.collect(notifications::unreadChanged)
    }

    fun dispose() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removePropertyChangeListener(ACTIVE_WINDOW, activeWindowChanged)
        scope?.cancel(); scope = null
        arrivals = null
        disposeDesktopFriendsNotifications()
        sink?.dispose(); sink = null
    }

    private fun showWindow() = SwingUtilities.invokeLater { DesktopTraySupport.showMainWindow() }

    private const val ACTIVE_WINDOW = "activeWindow"
}
