package com.fileapex.cloud.drive

actual object DriveSyncScheduler {
    actual fun ensureScheduled() {}

    actual fun cancel() {}

    actual fun enqueueImmediateSweep() {}
}
