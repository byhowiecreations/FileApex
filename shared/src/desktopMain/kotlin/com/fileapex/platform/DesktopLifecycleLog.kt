package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

object DesktopLifecycleLog {
    private const val LOG_NAME = "desktop-lifecycle.log"
    private const val MAX_BYTES = 512 * 1024
    private val processStartNs = AtomicLong(0L)

    fun markProcessStart() {
        processStartNs.compareAndSet(0L, System.nanoTime())
        com.fileapex.security.tls.PeerTlsRoutes.journal = { log(it) }
        log("process start, version ${com.fileapex.update.FileApexAppVersion.NAME}")
    }

    fun log(message: String) {
        cancellableCatching("DesktopLifecycleLog log") {
            val file = DesktopPlatformPaths.applicationSupportDirectory().resolve(LOG_NAME)
            if (file.isFile && file.length() > MAX_BYTES) {
                val tail = file.readLines().takeLast(200).joinToString("\n")
                file.writeText(tail)
            }
            val start = processStartNs.get()
            val elapsed = if (start > 0L) {
                " +${(System.nanoTime() - start) / 1_000_000L}ms"
            } else {
                ""
            }
            file.appendText("${Instant.now()}$elapsed ${com.fileapex.util.LogRedactor.redact(message)}\n")
        }
    }
}
