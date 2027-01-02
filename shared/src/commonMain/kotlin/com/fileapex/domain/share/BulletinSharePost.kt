package com.fileapex.domain.share

import com.fileapex.data.bulletin.BulletinPostFile
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n

/** Posts what another app shared to the Bulletin Board: the text, or all files together. One instance per share, so a retry never posts twice. */
class BulletinSharePost(
    private val postText: suspend (String) -> Unit = { FileApexServices.bulletinSyncEngine.ingestSharedText(it) },
    private val postFiles: suspend (List<IncomingShareFile>, String) -> Unit = { files, caption ->
        FileApexServices.bulletinSyncEngine.ingestSharedFiles(files.map { BulletinPostFile(it.absolutePath, it.fileName) }, caption)
    }
) {
    /** The board serves a posted file from its path, so a staged copy must not be cleaned up once posted. */
    var holdsFiles = false
        private set

    suspend fun post(payload: IncomingSharePayload) {
        if (payload.isText) {
            postText(payload.text)
            return
        }
        check(payload.hasResolvedPaths) { AppI18n.t("nothing_to_post_bulletin") }
        if (holdsFiles) return
        postFiles(payload.files, payload.text)
        holdsFiles = true
    }
}
