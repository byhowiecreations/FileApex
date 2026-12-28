package com.fileapex.ui.tools

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.fileapex.platform.StorageFileEntry
import com.fileapex.ui.KeptState
import com.fileapex.ui.LocalKeptState
import com.fileapex.ui.theme.FileApexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class ToolsListOnFoldTest {
    private var time = 0L

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    @Test
    fun aFoldKeepsThePlaceInTheList() {
        val files = (100..180).map { StorageFileEntry("/r/file_$it.txt", "file_$it.txt", 1L, 1L, "text/plain") }
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            FileApexTheme(appTheme = AppTheme.CLEAN) {
                CompositionLocalProvider(LocalKeptState provides remember { KeptState() }) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val scope = rememberCoroutineScope()
                        if (maxWidth >= 600.dp) Row { FileListPage(files, scope, {}, {}) } else Column { FileListPage(files, scope, {}, {}) }
                    }
                }
            }
        }
        fun frames() = repeat(5) { time += 16; scene.render(time * 1_000_000L).close() }
        fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        fun firstFile() = nodes().filter { it.boundsInRoot.height > 0f }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }.first { it.startsWith("file_") }
        try {
            frames()
            nodes().last { SemanticsActions.ScrollToIndex in it.config }.config[SemanticsActions.ScrollToIndex].action!!.invoke(40)
            frames()
            val shown = firstFile()
            assertNotEquals("file_100.txt", shown)
            for (px in listOf(500, 1000)) {
                scene.constraints = Constraints.fixed(px, 800)
                frames()
                assertEquals("at $px", shown, firstFile())
            }
        } finally {
            scene.close()
        }
    }
}
