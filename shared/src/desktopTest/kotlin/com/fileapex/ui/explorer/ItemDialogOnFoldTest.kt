package com.fileapex.ui.explorer

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.AppTheme
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.ui.ExplorerMutations
import com.fileapex.ui.KeptState
import com.fileapex.ui.LocalExplorerMutations
import com.fileapex.ui.LocalKeptState
import com.fileapex.ui.theme.FileApexTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class ItemDialogOnFoldTest {
    private var time = 0L
    private val item = RemoteFileItem(name = "a.txt", absolutePath = "/r/a.txt", sizeBytes = 1, lastModified = 1, isDirectory = false, mimeType = "text/plain")
    private val renamed = mutableListOf<String>()
    private val mutations = ExplorerMutations(
        photosAlbumOf = { null }, rename = { _, name -> renamed += name }, compress = {}, uncompress = {}, delete = {}, move = { _, _ -> }, importDropped = {}
    )

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    @Test
    fun aHalfTypedNameStaysAndStartsOverWhenOpenedAgain() {
        var dialog: MutableState<ItemDialog?>? = null
        val scene = ImageComposeScene(width = 1000, height = 800, density = Density(1f)) {
            FileApexTheme(appTheme = AppTheme.CLEAN) {
                CompositionLocalProvider(LocalKeptState provides remember { KeptState() }, LocalExplorerMutations provides mutations) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val page: @Composable () -> Unit = {
                            dialog = rememberItemDialog()
                            ItemDialogHost()
                        }
                        if (maxWidth >= 600.dp) Row { page() } else Column { page() }
                    }
                }
            }
        }
        fun frames() = repeat(6) { time += 16; scene.render(time * 1_000_000L).close() }
        fun fields() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }.filter { SemanticsActions.SetText in it.config }
        fun typed() = fields().map { it.config.getOrNull(SemanticsProperties.EditableText)?.text }
        try {
            frames()
            dialog!!.value = ItemDialog(ItemDialogKind.Rename, item, isRemote = false)
            frames()
            assertEquals(listOf("a.txt"), typed())
            fields().single().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("half"))
            frames()
            for (px in listOf(500, 1000)) {
                scene.constraints = Constraints.fixed(px, 800)
                frames()
                assertEquals("at $px", listOf("half"), typed())
            }
            dialog!!.value = null
            frames()
            assertEquals(emptyList<String>(), typed())
            dialog!!.value = ItemDialog(ItemDialogKind.Rename, item, isRemote = false)
            frames()
            assertEquals(listOf("a.txt"), typed())
        } finally {
            scene.close()
        }
    }

    /** The menu only asks for a dialog, so every page that shows the menu has to show the dialogs too. */
    @Test
    fun everyPageWithTheItemMenuShowsItsDialogs() {
        for (page in listOf("explorer/ExplorerBodyOverlays.kt", "StorageToolsScreen.kt")) {
            assertTrue(page, File("src/commonMain/kotlin/com/fileapex/ui/$page").readText().contains("ItemDialogHost()"))
        }
    }
}
