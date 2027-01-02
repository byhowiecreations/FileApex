package com.fileapex.platform

import java.util.concurrent.atomic.AtomicBoolean

object ClipboardShareSuppressor {
    private val applying = AtomicBoolean(false)

    var isApplyingRemote: Boolean
        get() = applying.get()
        internal set(value) {
            applying.set(value)
        }
}
