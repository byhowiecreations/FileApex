package com.fileapex.domain.clipboard

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock

/**
 * Text seen on screen in another app, which stands in for a clip Android does not let this app read. It belongs to the
 * app it was seen in and to one copy, so a later copy of a picture is never taken for it.
 */
class ClipboardCopyMemory {
    private class Seen(val app: String?, val text: String, val endedAtMs: Long? = null)

    private val lock = Lock()
    private var selection: Seen? = null
    private var typed: Seen? = null

    fun selected(app: String?, text: String) = lock.withLock { selection = Seen(app, text) }

    /** Apps often drop the selection as part of copying, before the copy itself is reported. */
    fun selectionEnded(nowMs: Long) = lock.withLock {
        selection = selection?.let { if (it.endedAtMs == null) Seen(it.app, it.text, nowMs) else it }
    }

    fun typed(app: String?, text: String) = lock.withLock { typed = Seen(app, text) }

    /** [apps] are the apps the copy may have come from; empty when that is unknown. */
    fun selection(apps: Set<String>, nowMs: Long): String? = lock.withLock {
        selection?.takeIf { seen ->
            (apps.isEmpty() || seen.app in apps) && (seen.endedAtMs == null || nowMs - seen.endedAtMs <= ENDED_SELECTION_MS)
        }?.text
    }

    /** Only a guess at what was copied, for when nothing better can be read. */
    fun typed(apps: Set<String>): String? = lock.withLock { typed?.takeIf { it.app in apps }?.text }

    fun published() = lock.withLock {
        selection = null
        typed = null
    }

    companion object {
        const val ENDED_SELECTION_MS = 1_000L
    }
}
