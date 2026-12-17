package com.fileapex.ui.dnd

import androidx.compose.ui.geometry.Offset
import com.fileapex.presentation.TransferDropUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlickDropLinkTest {
    private val at = Offset(120f, 40f)

    @Test
    fun aLocalFileLinkBecomesARequestWithTheDropPosition() {
        val link = TransferDropUri.build(null, "/storage/emulated/0/Download/photo one.jpg", "photo one.jpg", 10L)
        val request = FlickDropLink.requestFor(link, at)
        assertNotNull(request)
        assertEquals("/storage/emulated/0/Download/photo one.jpg", request!!.path)
        assertEquals("photo one.jpg", request.label)
        assertEquals(at, request.start)
    }

    @Test
    fun aFileFromAnotherDeviceIsNotSentByFlick() {
        val link = TransferDropUri.build("fx-abc", "/sdcard/a.jpg", "a.jpg", 10L)
        assertNull(FlickDropLink.requestFor(link, at))
    }

    @Test
    fun textThatIsNotAFileLinkIsIgnored() {
        assertNull(FlickDropLink.requestFor("hello", at))
        assertNull(FlickDropLink.requestFor("", at))
    }

    @Test
    fun anyFileAppLinkDroppedInTheZoneIsConsumedSoNoFolderMovesIt() {
        assertEquals(true, FlickDropLink.consumes(TransferDropUri.build("fx-abc", "/sdcard/a.jpg", "a.jpg", 10L)))
        assertEquals(true, FlickDropLink.consumes(TransferDropUri.build(null, "/sdcard/a.jpg", "a.jpg", 10L)))
        assertEquals(false, FlickDropLink.consumes("hello"))
    }
}
