package com.fileapex.platform


import kotlin.concurrent.Volatile

object ClipboardShareChrome {
    @Volatile
    var listener: (() -> Unit)? = null

    fun fire() {
        listener?.invoke()
    }
}
