package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.tempDirectory
import com.fileapex.io.writeText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppleDirectoryWatchTest {
    private val root = File(tempDirectory(), "fa-watch-${kotlin.random.Random.nextLong().toString(16).removePrefix("-")}")

    init { root.mkdirs() }

    @AfterTest fun clean() { deleteTree(root.path) }

    @Test fun aNewEntryInTheWatchedFolderNotifies() = runBlocking<Unit> {
        val changes = Channel<Unit>(Channel.UNLIMITED)
        val watch = watchLocalDirectory(root.path) { changes.trySend(Unit) }
        try {
            File(root, "new.txt").writeText("x")
            withTimeout(5_000) { changes.receive() }
        } finally {
            watch.close()
        }
    }

    @Test fun afterCloseNothingNotifiesAndCloseTwiceIsHarmless() = runBlocking<Unit> {
        val changes = Channel<Unit>(Channel.UNLIMITED)
        val watch = watchLocalDirectory(root.path) { changes.trySend(Unit) }
        watch.close()
        watch.close()
        File(root, "late.txt").writeText("x")
        assertNull(withTimeoutOrNull(700) { changes.receive() })
    }

    @Test fun aMissingFolderCannotBeWatched() {
        assertFailsWith<IllegalStateException> { watchLocalDirectory(File(root, "nope").path) {} }
    }
}
