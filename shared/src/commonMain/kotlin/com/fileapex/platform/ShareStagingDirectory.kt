package com.fileapex.platform

/** Where shares without a readable file path are copied; null where the app makes no such copies. */
expect fun shareStagingDirectory(): String?
