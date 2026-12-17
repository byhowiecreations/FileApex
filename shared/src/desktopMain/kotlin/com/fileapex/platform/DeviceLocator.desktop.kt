package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.awt.Toolkit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

actual fun stopLocalLocatorSound() = Unit

actual fun triggerLocalLocatorSound(continuous: Boolean) {
    CoroutineScope(Dispatchers.Default).launch {
        cancellableCatching("DeviceLocator triggerLocalLocatorSound") {
            if (!DesktopDisplayEnv.awtUsable()) return@cancellableCatching
            val toolkit = Toolkit.getDefaultToolkit()
            repeat(4) {
                toolkit.beep()
                delay(350)
            }
        }
    }
}
