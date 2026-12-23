package com.fileapex.data.seal

import com.fileapex.data.db.seal.DbFieldKeys
import com.fileapex.data.db.seal.FieldSealer
import kotlin.concurrent.Volatile

/**
 * Text the app keeps on disk, sealed with the database field key (AES-256-GCM, the key lives in the platform vault).
 * [purpose] is bound in as associated data, so a value cannot be moved to another store. Without a key nothing is
 * written in clear text and a sealed value reads as empty; text left in clear by an older version is returned as is and
 * sealed in place the first time it is read.
 */
object SealedText {
    private const val TABLE = "file"

    /** The key lookup; tests replace it. */
    @Volatile
    internal var sealerProvider: () -> FieldSealer? = { DbFieldKeys.sealer() }

    fun seal(purpose: String, plain: String): String? = sealerProvider()?.seal(TABLE, purpose, plain)

    /** The plain text, or null when [stored] is sealed and cannot be opened (no key, wrong purpose, altered). */
    fun open(purpose: String, stored: String): String? {
        if (!stored.startsWith(FieldSealer.PREFIX)) return stored
        return sealerProvider()?.open(TABLE, purpose, stored)
    }
}
