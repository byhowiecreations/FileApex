package com.fileapex.platform

import com.fileapex.io.File

expect fun openLocalFile(absolutePath: String, displayName: String = "")

/** The explicit Install command for a local package, routed by [com.fileapex.update.ApkInstallPolicy]. Blocking: call off the main thread. */
expect fun installLocalPackage(absolutePath: String)

/** Android: the system "Open with" chooser. Desktop opens in the default app, which plain Open already does, so it is not offered there. */
expect fun openLocalFileWith(absolutePath: String)

/** Android: the system share sheet. Desktop has no share sheet reachable from the JVM, so it is not offered there. */
expect fun shareLocalFiles(absolutePaths: List<String>)

/** Desktop: selects the item in Finder, File Explorer or the Linux file manager. Android shows it in this app's own file screen. */
expect fun showInSystemFileManager(absolutePath: String)

/** The i18n key naming [showInSystemFileManager] here: Finder, File Explorer, the file manager, or this app's folder view. */
expect fun systemFileManagerLabelKey(): String

/** Opens the folder that holds [absolutePath] in this app's own file screen. */
fun revealInFolder(absolutePath: String) {
    com.fileapex.presentation.LocalExplorerNavigation.showFile(absolutePath)
}
