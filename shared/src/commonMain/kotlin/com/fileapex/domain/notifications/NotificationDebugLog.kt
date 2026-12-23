package com.fileapex.domain.notifications

import com.fileapex.io.*
import com.fileapex.util.TimeUtils
import com.fileapex.util.formatClockTime
import com.fileapex.util.cancellableCatching

/**
 * TEMPORARY test aid for tracing how notification counts change on the computer.
 * Writes metadata only (source, short key hash, package, kind, counts), never titles or text, to
 * ~/Library/Logs/FileApex-notifications.log on a Mac.
 *
 * REMEMBER: set [ENABLED] to false (or delete this file and its call sites) once testing is done.
 */
internal object NotificationDebugLog {
    const val ENABLED = false

    private val file: File? by lazy { if (ENABLED) notificationDebugLogFile() else null }

    fun short(key: String): String = key.hashCode().toUInt().toString(16).takeLast(6)

    fun log(message: String) {
        val target = file ?: return
        cancellableCatching("NotificationDebugLog: append") {
            val stamp = formatClockTime(TimeUtils.now())
            target.appendText("$stamp ${com.fileapex.util.LogRedactor.redact(message)}\n")
        }
    }

    fun summary(items: List<NotificationPayload>): String =
        "n=${items.size} emails=${items.count { it.kind == NotificationKind.EMAIL }} " +
            items.joinToString(" ") { "${short(it.sourceDeviceId)}:${short(it.key)}/${it.kind.name.take(1)}" }
}
