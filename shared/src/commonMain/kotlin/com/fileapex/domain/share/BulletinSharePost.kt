package com.fileapex.domain.share

import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n

/** Posts what another app shared to the Bulletin Board. One instance per share, so a retry posts only the files still missing. */
class BulletinSharePost(
    private val postText: suspend (String) -> Unit = { FileApexServices.bulletinSyncEngine.ingestSharedText(it) },
    private val postFile: suspend (IncomingShareFile, String) -> Unit = { file, caption ->
        FileApexServices.bulletinSyncEngine.ingestSharedFile(file.absolutePath, file.fileName, file.sizeBytes, caption)
    }
) {
    private val postedPaths = mutableSetOf<String>()

    /** The board serves a posted file from its path, so a staged copy must not be cleaned up once posted. */
    val holdsFiles: Boolean get() = postedPaths.isNotEmpty()

    suspend fun post(payload: IncomingSharePayload) {
        if (payload.isText) {
            postText(payload.text)
            return
        }
        check(payload.hasResolvedPaths) { AppI18n.t("nothing_to_post_bulletin") }
        payload.files.forEachIndexed { index, file ->
            if (file.absolutePath in postedPaths) return@forEachIndexed
            postFile(file, if (index == 0) payload.text else "")
            postedPaths += file.absolutePath
        }
    }
}
