package com.fileapex.domain.devices

import com.fileapex.io.File
import com.fileapex.platform.appSupportDirectory

actual fun createDeviceIconStore(): DeviceIconStore = SealedFileDeviceIconStore(File(File(appSupportDirectory()), "device-icons"))
