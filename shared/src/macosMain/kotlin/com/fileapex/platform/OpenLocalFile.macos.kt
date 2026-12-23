package com.fileapex.platform

actual fun openLocalFile(absolutePath: String, displayName: String) {}

actual fun installLocalPackage(absolutePath: String) {}

actual fun openLocalFileWith(absolutePath: String) {}

actual fun shareLocalFiles(absolutePaths: List<String>) {}

actual fun showInSystemFileManager(absolutePath: String) {}

actual fun systemFileManagerLabelKey(): String = ""
