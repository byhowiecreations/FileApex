package com.fileapex.wear

enum class WatchAppState { NoWatch, Missing, Installed }

/** Whether a connected Wear OS watch has the watch app. Always [WatchAppState.NoWatch] where there is none for it. */
expect suspend fun watchAppState(): WatchAppState

/** Opens the watch app's page in Google Play on the watch; false when the watch did not take it. */
expect suspend fun openWatchAppInstall(): Boolean
