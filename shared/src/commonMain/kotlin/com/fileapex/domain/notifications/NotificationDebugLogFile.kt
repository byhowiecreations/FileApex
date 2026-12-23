package com.fileapex.domain.notifications

import com.fileapex.io.File

/** Where the temporary notification trace goes on this machine, or null when it must not be written. */
internal expect fun notificationDebugLogFile(): File?
