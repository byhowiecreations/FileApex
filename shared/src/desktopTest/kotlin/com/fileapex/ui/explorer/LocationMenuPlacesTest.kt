package com.fileapex.ui.explorer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import com.fileapex.domain.browse.BrowsePlace
import com.fileapex.platform.ExternalFolders
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The system picker answers whenever it likes, also while the places menu is already open. */
class LocationMenuPlacesTest {
    private var granted = listOf("/home")
    private var gone = false
    private var open by mutableStateOf(false)
    private var shown = emptyList<String>()
    private var frame = 0L

    private val scene = ImageComposeScene(width = 10, height = 10, coroutineContext = Dispatchers.Unconfined) {
        shown = rememberPlaces(open) { if (gone) throw IOException("no answer") else granted.map { BrowsePlace(it, it, isDrive = true) } }.map { it.path }
    }

    @After
    fun close() = scene.close()

    private fun settle() = repeat(4) { scene.render(frame++ * 16_000_000L) }

    @Test
    fun aFolderGrantedWhileTheMenuIsOpenShowsAtOnce() {
        settle()
        assertEquals("nothing is read before the menu opens", emptyList<String>(), shown)
        open = true
        settle()
        assertEquals(listOf("/home"), shown)
        granted = listOf("/home", "/granted")
        ExternalFolders.changed()
        settle()
        assertEquals(listOf("/home", "/granted"), shown)
    }

    @Test
    fun aDeviceThatGoesAwayKeepsTheLastPlacesInsteadOfCrashingTheScreen() {
        open = true
        settle()
        gone = true
        ExternalFolders.changed()
        settle()
        assertEquals(listOf("/home"), shown)
        gone = false
        granted = listOf("/home", "/back")
        ExternalFolders.changed()
        settle()
        assertEquals(listOf("/home", "/back"), shown)
    }
}
