package com.fileapex.util

import com.fileapex.io.*
import kotlinx.io.IOException

/**
 * Removes a file that is already of no use (a part file, a ledger, a stale key marker). A missing file is fine. A file
 * that cannot be removed is logged by [what] and the exception class only, never the path.
 */
fun File.deleteLogged(what: String) {
    try {
        deleteIfExists()
    } catch (error: IOException) {
        println("$what failed - ${error::class.simpleName}")
    }
}
