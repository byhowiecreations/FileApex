package com.fileapex.platform

actual object ServiceWatchdog {
    actual fun markCleanStop() {}

    actual fun scheduleNextAlarmIfEnabled() {}

    actual fun scheduleImmediateAlarmIfEnabled() {}

    actual fun cancelAlarm() {}

    actual fun onPreferenceChanged(enabled: Boolean) {}
}
