package com.fileapex.platform

import android.os.Environment
import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching
import java.io.File

actual fun downloadsFolderDisplayLabel(): String {
    val resolved = defaultDownloadsDir()
    val storageRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
    return if (resolved.startsWith("$storageRoot/")) {
        resolved.removePrefix("$storageRoot/")
    } else {
        resolved
    }
}

actual fun defaultDownloadsDir(): String {
    val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val sharing = FileApexServices.settings.sharing
    val dir = cancellableCatching("DownloadsPaths defaultDownloadsDir") {
        ReceiveFolder.resolve(sharing.receiveFolder.value, downloads, sharing.receiveInSubfolder.value)
    }.getOrElse {
        File(downloads, DownloadsPaths.FOLDER_NAME).also { fallback ->
            cancellableCatching("DownloadsPaths fallback mkdirs") {
                if (!fallback.exists()) fallback.mkdirs()
            }
        }
    }
    return dir.absolutePath
}

actual fun defaultMediaReceiveDir(): String? {
    val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
    val dir = File(dcim, DownloadsPaths.FOLDER_NAME)
    cancellableCatching("DownloadsPaths defaultMediaReceiveDir") {
        if (!dir.exists()) dir.mkdirs()
    }
    return dir.absolutePath
}
