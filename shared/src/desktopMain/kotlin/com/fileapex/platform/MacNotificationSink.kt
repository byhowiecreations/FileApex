package com.fileapex.platform

import com.fileapex.util.sha256Hex
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native

internal fun interface MacNotificationCallback : Callback { fun invoke(id: String) }

internal interface MacNotificationNative : Library {
    fun fileapex_notifications_install(callback: MacNotificationCallback): Int
    fun fileapex_notifications_permission()
    fun fileapex_notifications_status(): Int
    fun fileapex_notifications_post(id: String, title: String, body: String, keep: Int)
    fun fileapex_notifications_remove(id: String)
}

internal class MacNotificationSink(private val native: MacNotificationNative) : DesktopNotificationSink {
    private val actions = LinkedHashMap<String, () -> Unit>()
    // JNA callbacks must remain strongly reachable until the native delegate is gone.
    private val callback = MacNotificationCallback { id -> synchronized(actions) { actions.remove(id) }?.invoke() }

    init { check(native.fileapex_notifications_install(callback) == 1) { "Native notifications need an app bundle" } }

    override fun post(id: String, title: String, body: String, keep: Boolean, onOpen: () -> Unit) {
        val key = nativeId(id)
        synchronized(actions) {
            actions[key] = onOpen
            while (actions.size > 64) {
                val oldest = actions.keys.first()
                actions.remove(oldest)
                native.fileapex_notifications_remove(oldest)
            }
        }
        native.fileapex_notifications_post(key, title, body, if (keep) 1 else 0)
    }

    override fun remove(id: String) {
        val key = nativeId(id)
        synchronized(actions) { actions.remove(key) }
        native.fileapex_notifications_remove(key)
    }

    fun requestPermission() = native.fileapex_notifications_permission()

    /** True when macOS is set to show nothing from FileApex. Waits for macOS to answer, so never on the UI thread. */
    fun isBlocked(): Boolean = native.fileapex_notifications_status() == STATUS_BLOCKED

    override fun dispose() {
        synchronized(actions) {
            actions.keys.forEach { native.fileapex_notifications_remove(it) }
            actions.clear()
        }
    }

    private fun nativeId(id: String) = "fileapex-" + sha256Hex(id.encodeToByteArray())

    companion object {
        const val STATUS_ALLOWED = 1
        const val STATUS_BLOCKED = 2

        fun load(): MacNotificationSink? {
            if (!DesktopPlatformPaths.isMacOs()) return null
            val file = DesktopMacTrayBridge.resolveDylib() ?: return null
            return try { MacNotificationSink(Native.load(file.absolutePath, MacNotificationNative::class.java)) }
            catch (e: LinkageError) { println("DesktopNotifications: native notifications unavailable :: ${e::class.simpleName}"); null }
            catch (e: IllegalStateException) { println("DesktopNotifications: native notifications require a packaged app"); null }
        }
    }
}
