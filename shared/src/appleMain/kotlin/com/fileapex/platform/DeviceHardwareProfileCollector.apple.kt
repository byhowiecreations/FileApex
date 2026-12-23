package com.fileapex.platform

import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.presentation.DeviceHardwareProfile

actual fun localDeviceHardwareProfile(): DeviceHardwareProfile = DeviceHardwareProfile(
    os = "ios",
    platform = currentPlatformLabel(),
    deviceMake = "Apple",
    deviceModel = AppleDeviceInfo.model
)

actual fun localHardwareFingerprint(): Map<String, String> = emptyMap()
