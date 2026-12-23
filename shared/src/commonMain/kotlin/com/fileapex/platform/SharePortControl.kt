package com.fileapex.platform


import kotlin.concurrent.Volatile

sealed interface SharePortResult {
    data object Invalid : SharePortResult
    data object Unchanged : SharePortResult
    data object Busy : SharePortResult
    data class Saved(val port: Int) : SharePortResult
}

/** What the UI sees of the share port. A platform that lets the user change it installs a [Handler]; Android installs none. */
object SharePortControl {
    interface Handler {
        fun current(): Int
        fun apply(port: Int): SharePortResult
    }

    @Volatile
    var handler: Handler? = null

    val available: Boolean
        get() = handler != null
}
