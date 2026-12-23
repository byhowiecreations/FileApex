package com.fileapex.platform

actual fun listStorageVolumes(): List<StorageVolume> = ExternalFolders.access?.openFolders().orEmpty()
