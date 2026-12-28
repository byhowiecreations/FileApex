package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.ExplorerViewMode
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.presentation.explorer.ExplorerScrollMemory
import com.fileapex.ui.AdaptiveExplorerView
import com.fileapex.ui.theme.FileApexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The wide layout shows a folder pane and the phone layout an "up" row; the listing has to stay on the same file in both. */
@OptIn(ExperimentalComposeUiApi::class)
class ExplorerScrollOnFoldTest {
    private val files = (100..199).map { RemoteFileItem("file_$it.txt", "/r/f/file_$it.txt", 1, 0, false, "text/plain") }
    private var time = 0L

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    private fun check(mode: ExplorerViewMode) {
        val folder = mutableStateOf("/r/f")
        val memory = ExplorerScrollMemory()
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            FileApexTheme(appTheme = AppTheme.SIMPLE) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    AdaptiveExplorerView(
                        isWideDisplay = maxWidth >= 600.dp, viewMode = mode, panePath = "/r", paneDirectories = emptyList(),
                        contentDirectories = emptyList(), contentFiles = files, selectedFolderPath = folder.value, canNavigateUp = true,
                        isSelectionMode = false, selectedFileIds = emptySet(), onNavigateUp = {}, onPaneFolderClick = {},
                        onContentDirectoryClick = {}, onFileOpen = {}, onFileLongPress = {}, contentDropPath = folder.value,
                        scrollMemory = memory
                    )
                }
            }
        }
        fun frames() = repeat(5) { time += 16; scene.render(time * 1_000_000L).close() }
        fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        fun firstFile() = nodes().filter { it.boundsInRoot.height > 0f }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }.first { it.startsWith("file_") }
        try {
            frames()
            assertEquals("file_100.txt", firstFile())
            nodes().last { SemanticsActions.ScrollToIndex in it.config }.config[SemanticsActions.ScrollToIndex].action!!.invoke(40)
            frames()
            val shown = firstFile()
            assertNotEquals("file_100.txt", shown)
            for (px in listOf(500, 1000, 500)) {
                scene.constraints = Constraints.fixed(px, 800)
                frames()
                val now = firstFile()
                if (mode == ExplorerViewMode.List) assertEquals("at $px", shown, now) else assertNotEquals("at $px", "file_100.txt", now)
            }
            folder.value = "/r/other"
            frames()
            assertEquals("another folder starts at its top", "file_100.txt", firstFile())
        } finally {
            scene.close()
        }
    }

    @Test
    fun theListStaysOnTheSameFile() = check(ExplorerViewMode.List)

    @Test
    fun theGridDoesNotJumpToTheTop() = check(ExplorerViewMode.Grid)
}
