package com.fileapex.platform

import com.fileapex.util.randomUuidString

actual fun generateDeviceId(): String = randomUuidString()
