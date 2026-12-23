package com.fileapex.platform

actual fun fullDiskAccessSupported(): Boolean = false

actual fun isFullDiskAccessGranted(): Boolean = false

actual fun openFullDiskAccessSettings() {}
