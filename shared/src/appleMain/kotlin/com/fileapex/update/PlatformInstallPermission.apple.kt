package com.fileapex.update

import androidx.compose.runtime.Composable

actual object PlatformInstallPermission {
    actual fun canRequestPackageInstalls(): Boolean = false
}

@Composable actual fun rememberRequestInstallUnknownAppsPermission(): () -> Unit = {}
