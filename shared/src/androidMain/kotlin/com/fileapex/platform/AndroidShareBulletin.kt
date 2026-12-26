package com.fileapex.platform

import android.content.Context
import android.content.Intent
import com.fileapex.domain.share.BulletinSharePost
import com.fileapex.domain.share.IncomingSharePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AndroidShareBulletin {
    suspend fun ingestShareIntent(context: Context, intent: Intent) = withContext(Dispatchers.IO) {
        val sharedText = AndroidShareIntake.extractSharedText(intent)?.trim().orEmpty()
        val uris = AndroidShareIntake.extractStreamUris(intent)
        val payload = when {
            sharedText.isNotBlank() && (
                AndroidShareIntake.isWebPageLinkShare(intent) ||
                    intent.type?.trim().orEmpty().startsWith("text/")
                ) -> {
                IncomingSharePayload(sessionId = "", files = emptyList(), text = sharedText)
            }
            uris.isNotEmpty() -> AndroidShareIntake.stageShareUris(context, uris).copy(text = sharedText)
            else -> IncomingSharePayload(sessionId = "", files = emptyList(), text = sharedText)
        }
        BulletinSharePost().post(payload)
    }
}
