package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Test

/** iOS asks for Photos once. After a refusal only its Settings can change it, so tapping Media has to say so. */
class PhotosRefusedTest {
    private class Access(override val photosRefused: Boolean, private val answer: String?) : ExternalFolderAccess {
        var asked = 0
        override val photosRoot = "/library"
        override fun pickFolder() = Unit
        override fun openFolders() = emptyList<StorageVolume>()
        override fun forget(path: String) = Unit
        override fun cacheBytes() = 0L
        override fun clearCache() = Unit
        override fun openPhotos(onDone: (String?) -> Unit) { asked++; onDone(answer) }
    }

    private fun tap(access: Access): List<String> = buildList {
        access.openPhotosOrExplain(onOpen = { add("open $it") }, explain = { add("explain") })
    }

    @Test
    fun anEarlierRefusalIsExplainedInsteadOfAskingAgain() {
        val access = Access(photosRefused = true, answer = null)
        assertEquals(listOf("explain"), tap(access))
        assertEquals(0, access.asked)
    }

    @Test
    fun theFirstQuestionOpensTheAlbumOrLeavesThePersonAlone() {
        assertEquals(listOf("open /library/Photos"), tap(Access(photosRefused = false, answer = "/library/Photos")))
        assertEquals(emptyList<String>(), tap(Access(photosRefused = false, answer = null)))
    }
}
