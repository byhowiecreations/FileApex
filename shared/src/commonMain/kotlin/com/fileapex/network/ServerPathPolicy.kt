package com.fileapex.network

import com.fileapex.util.PathUtils

internal fun FileApexServer.isPathAllowed(absolutePath: String): Boolean {
    val root = identityProvider().rootPath
    val normalized = PathUtils.normalize(absolutePath)
    if (normalized == PathUtils.normalize(root)) return true
    if (normalized == "/" || PathUtils.hasParentSegment(absolutePath)) return false
    // Resolved on disk, so a link must not lead out. The receive folder is this device's own choice and is always allowed.
    val inbox = receiveFolder()
    return PathUtils.isConfinedOnDisk(absolutePath, root) ||
        (inbox.isNotBlank() && PathUtils.normalize(inbox) != "/" && PathUtils.isConfinedOnDisk(absolutePath, inbox)) ||
        com.fileapex.platform.DownloadsPaths.isTypeLanding(absolutePath) ||
        SharedDrives.holds(sharedVolumes(), absolutePath)
}

/** The path a browse or download asks for; blank, "/" and "\\" mean the shared root. */
internal fun FileApexServer.sharedPath(rawPath: String): String =
    if (rawPath.isBlank() || rawPath == "/" || rawPath == "\\") identityProvider().rootPath else rawPath

/** Strictly inside the shared root or a shared drive: a root, a drive, blank and "/" are never deletable. */
internal fun FileApexServer.isDeletablePath(absolutePath: String): Boolean =
    SharedDrives.deletable(listOf(identityProvider().rootPath) + sharedVolumes().map { it.path }, absolutePath)

/**
 * The `targetPath` of an upload-style request. `@inbox/<name>` means "your own receive folder" and is expanded here,
 * so the sender never needs to know this device's folders; null when missing or when it climbs out of the folder.
 */
internal fun FileApexServer.targetPathParam(call: io.ktor.server.application.ApplicationCall): String? {
    val raw = call.request.queryParameters["targetPath"]?.trim() ?: return null
    val inbox = receiveFolder()
    val landing = if (InboxTarget.isInbox(raw)) {
        val cleanedName = com.fileapex.platform.storableEntryName(raw.substringAfterLast('/').substringAfterLast('\\'), inbox)
        com.fileapex.platform.DownloadsPaths.landingFolder(cleanedName, inbox, insideFolder = InboxTarget.namesFolder(raw))
    } else {
        inbox
    }
    return InboxTarget.resolve(raw, landing)
}

/** After a change made for another device, so the next listing it asks for shows the change instead of the cached folder. */
internal fun FileApexServer.forgetListings(folders: List<String>) = folders.forEach { localFiles.invalidateCache(it) }
