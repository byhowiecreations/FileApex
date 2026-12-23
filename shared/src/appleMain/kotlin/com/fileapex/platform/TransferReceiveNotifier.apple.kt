package com.fileapex.platform

actual fun notifyFilesReceived(fileNames: List<String>, localPaths: List<String>) = PhotosLibrarySaver.save(localPaths)
