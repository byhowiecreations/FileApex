package com.fileapex.platform

import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.valueForKey

/** Read by key because the Kotlin binding exposes the property on iOS only and the Mac target shares this file. */
actual fun isTransferLowPowerMode(): Boolean =
    (NSProcessInfo.processInfo.valueForKey("lowPowerModeEnabled") as? NSNumber)?.boolValue ?: false
