package com.fileapex.platform

import com.fileapex.io.File

/**
 * Marks [file] with the operating system's "downloaded from the internet" attribute on macOS
 * (`com.apple.quarantine`) and Windows (`Zone.Identifier` ADS) so opening programs or scripts
 * received from a friend triggers the system warning. No-op on Linux, Android, and iOS.
 */
expect fun markReceivedFromInternet(file: File)
