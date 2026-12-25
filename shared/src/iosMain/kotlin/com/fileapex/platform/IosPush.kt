@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.di.FileApexServices
import com.fileapex.push.PushAddress
import com.fileapex.push.ThisIphone
import com.fileapex.push.profileUsesPushSandbox
import com.fileapex.security.crypto.toByteArray
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSISOLatin1StringEncoding
import platform.Foundation.NSString
import platform.Foundation.stringWithContentsOfFile
import platform.UIKit.UIApplication
import platform.UIKit.registerForRemoteNotifications
import platform.UIKit.unregisterForRemoteNotifications

/** Registers this iPhone with Apple, so a paired device can say that a file waits while the app is closed. */
object IosPush {
    /** What the relay names the notification, so a newer one replaces it and it can be taken away here. */
    private const val FILE_WAITING = "file-waiting"
    private val opened = MutableStateFlow(0)
    private var registered = false

    /**
     * Asks for notifications once there is a paired device, which is when they mean something.
     * Also run each time the app comes to the front: the owner may have changed the permission in Settings, and Apple may give a new address.
     */
    fun start(scope: CoroutineScope) {
        ThisIphone.openSettings = ::openAppSettings
        scope.launch {
            val paired = FileApexServices.deviceRepository.observeDevices().map { devices -> devices.any { !it.isRemoved } }.distinctUntilChanged()
            combine(paired, opened) { on, _ -> on }.collect { on -> if (on) register() else unregister() }
        }
    }

    /** The app is open, so files arrive by themselves and the notice is out of date. */
    fun appOpened() {
        IosNotifications.retract(listOf(FILE_WAITING))
        opened.value++
    }

    private fun register() = IosNotifications.requestPermission { granted ->
        if (!granted) ThisIphone.address.value = PushAddress()
        else runOnMain {
            registered = true
            UIApplication.sharedApplication.registerForRemoteNotifications()
        }
    }

    private fun unregister() {
        ThisIphone.address.value = null
        runOnMain {
            if (registered) UIApplication.sharedApplication.unregisterForRemoteNotifications()
            registered = false
        }
    }

    fun addressArrived(token: NSData) {
        if (!registered) return
        val address = PushAddress(token.toByteArray().toHexString(), usesSandbox())
        if (address.isValid) ThisIphone.address.value = address
    }

    fun addressRefused(reason: String) = println("IosPush: Apple gave no push address - $reason")

    private fun usesSandbox(): Boolean {
        val profile = NSBundle.mainBundle.pathForResource("embedded", "mobileprovision") ?: return false
        return profileUsesPushSandbox(NSString.stringWithContentsOfFile(profile, NSISOLatin1StringEncoding, null).orEmpty())
    }
}
