package com.fileapex.ui.explorer

import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.fileapex.data.settings.AppTheme
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.ExplorerListOrdering
import com.fileapex.ui.AdaptiveExplorerView
import com.fileapex.ui.theme.FileApexTheme
import java.io.File
import java.nio.file.Files
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerDetailsTableRenderTest {
    private fun item(f: File) = RemoteFileItem(f.name, f.absolutePath, if (f.isDirectory) 0L else f.length(), f.lastModified(), f.isDirectory, "application/octet-stream")

    private val home: File = Files.createTempDirectory("explorer-table").toFile().also { root ->
        listOf("Applications", "Desktop", "Documents", "Downloads", "Movies", "Music").forEach { File(root, it).mkdirs() }
        File(root, "Downloads/Installers").mkdirs()
        File(root, "Downloads/Archive.dmg").writeBytes(ByteArray(2_000_000))
        File(root, "Downloads/notes.txt").writeBytes(ByteArray(1_500))
        File(root, "Downloads/photo.png").writeBytes(ByteArray(300_000))
        root.deleteOnExit()
    }

    private fun render(theme: AppTheme, sortMode: ExplorerSortMode?, png: String? = null): Bitmap {
        val dirs = (home.listFiles() ?: emptyArray()).filter { it.isDirectory }.map(::item)
        val inner = (File(home, "Downloads").listFiles() ?: emptyArray()).map(::item)
        val scene = ImageComposeScene(width = 1600, height = 900, density = Density(2f)) {
            FileApexTheme(appTheme = theme) {
                Box(Modifier.fillMaxSize().background(Color(0xFFF6F7F9))) {
                    AdaptiveExplorerView(
                        isWideDisplay = true,
                        viewMode = ExplorerViewMode.List,
                        panePath = home.absolutePath,
                        paneDirectories = ExplorerListOrdering.apply(dirs, "", ExplorerSortMode.Name),
                        contentDirectories = ExplorerListOrdering.apply(inner.filter { it.isDirectory }, "", ExplorerSortMode.Date),
                        contentFiles = ExplorerListOrdering.apply(inner.filter { !it.isDirectory }, "", ExplorerSortMode.Date),
                        selectedFolderPath = File(home, "Downloads").absolutePath,
                        canNavigateUp = false,
                        isSelectionMode = false,
                        selectedFileIds = emptySet(),
                        onNavigateUp = {}, onPaneFolderClick = {}, onContentDirectoryClick = {},
                        onFileOpen = {}, onFileLongPress = {},
                        sortMode = sortMode
                    )
                }
            }
        }
        scene.render(0L); scene.render(0L)
        val image = scene.render(0L)
        if (png != null) File(png).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val bmp = Bitmap.makeFromImage(image)
        scene.close()
        return bmp
    }

    private fun differing(a: Bitmap, b: Bitmap, x0: Int, x1: Int, y0: Int, y1: Int): Int {
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if (a.getColor(x, y) != b.getColor(x, y)) n++
        return n
    }

    @Test
    fun `wide Clean explorer draws the details table header and size and date cells`() {
        val withTable = render(AppTheme.CLEAN, ExplorerSortMode.Date, System.getenv("FILEAPEX_RENDER_PNG"))
        val without = render(AppTheme.CLEAN, null)
        assertTrue("table header and cells missing", differing(withTable, without, 800, 1600, 0, 900) > 500)
    }

    @Test
    fun `Freestyle keeps its own list without the table`() {
        val withTable = render(AppTheme.FREESTYLE, ExplorerSortMode.Date)
        val without = render(AppTheme.FREESTYLE, null)
        assertTrue("Freestyle must not change", differing(withTable, without, 0, 1600, 0, 900) == 0)
    }

    @Test
    fun `rows that scroll away do not show through the column header`() {
        val files = (10..60).map { RemoteFileItem("file $it.txt", "/home/file $it.txt", 5_000L * it, 1_700_000_000_000L, false, "text/plain") }
        val scene = ImageComposeScene(width = 1600, height = 900, density = Density(2f)) {
            FileApexTheme(appTheme = AppTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0E1A1C))) {
                    AdaptiveExplorerView(
                        isWideDisplay = true,
                        viewMode = ExplorerViewMode.List,
                        panePath = "/home",
                        paneDirectories = emptyList(),
                        contentDirectories = emptyList(),
                        contentFiles = files,
                        selectedFolderPath = "/home",
                        canNavigateUp = false,
                        isSelectionMode = false,
                        selectedFileIds = emptySet(),
                        onNavigateUp = {}, onPaneFolderClick = {}, onContentDirectoryClick = {},
                        onFileOpen = {}, onFileLongPress = {},
                        sortMode = ExplorerSortMode.Name
                    )
                }
            }
        }
        var time = 0L
        fun shot(): Bitmap {
            repeat(60) { time += 16_000_000L; scene.render(time).close() }
            return Bitmap.makeFromImage(scene.render(time))
        }
        val top = shot()
        scene.sendPointerEvent(PointerEventType.Move, Offset(1200f, 500f))
        val before = shot()
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(1200f, 500f), scrollDelta = Offset(0f, 3.3f))
        val after = shot()
        scene.close()
        assertTrue("the list has scrolled", differing(before, after, 700, 1600, 200, 900) > 500)
        assertEquals("the header stays clean", 0, differing(top, after, 700, 1600, 0, 60))
    }
}
