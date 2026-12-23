package com.fileapex.platform

actual fun downloadsFolderDisplayLabel(): String = "Files > FileApex"

actual fun defaultDownloadsDir(): String = defaultStorageRoot()

actual fun defaultMediaReceiveDir(): String? = null
