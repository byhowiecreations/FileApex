package com.fileapex.platform

import kotlin.concurrent.Volatile

sealed interface BackgroundServiceChange {
    /** Done: nothing else to do. */
    data object Applied : BackgroundServiceChange

    /** Written, but the running window app becomes the service only after a restart. */
    data object NeedsRestart : BackgroundServiceChange
    data class Failed(val reason: String) : BackgroundServiceChange
}

/** What the UI sees of the background service. A platform that can run it installs a [Handler]; Android and the other desktops install none. */
object BackgroundServiceControl {
    interface Handler {
        fun isOn(): Boolean
        fun setOn(on: Boolean): BackgroundServiceChange

        /** Closes this process and starts it again as the service with the window; false when that could not be arranged. */
        fun restartNow(): Boolean
    }

    @Volatile
    var handler: Handler? = null

    val available: Boolean
        get() = handler != null
}
