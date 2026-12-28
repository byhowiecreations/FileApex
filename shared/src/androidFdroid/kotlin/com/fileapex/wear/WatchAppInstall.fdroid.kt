package com.fileapex.wear

actual suspend fun watchAppState(): WatchAppState = WatchAppState.NoWatch

actual suspend fun openWatchAppInstall(): Boolean = false
