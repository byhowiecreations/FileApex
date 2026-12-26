package com.fileapex.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.ui.explorer.BulkRenameDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** On a phone the keyboard covers the preview and the Rename button, so it has to go once a number or the date is added. */
@OptIn(ExperimentalComposeUiApi::class)
class BulkRenameKeyboardTest {
    private val photo = RemoteFileItem("a.jpg", "/p/a.jpg", 1, 0, false, "")
    private var time = 0L
    private val scene = ImageComposeScene(width = 700, height = 1000, density = Density(1f)) {
        BulkRenameDialog(listOf(photo), setOf("a.jpg"), onDismiss = {}, onConfirm = {})
    }

    @After
    fun close() = scene.close()

    private fun frames() = repeat(30) {
        time += 16
        scene.render(time * 1_000_000L).close()
    }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
    private fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
    private fun fields() = nodes().filter { SemanticsActions.SetText in it.config }
    private fun focused() = fields().count { it.config.getOrNull(SemanticsProperties.Focused) == true }

    private fun press(node: SemanticsNode) {
        node.config[SemanticsActions.OnClick].action!!.invoke()
        frames()
    }

    @Test
    fun addingANumberClosesTheKeyboard() {
        frames()
        press(fields().last())
        assertEquals("the field is being typed in", 1, focused())
        press(nodes().first { it.config.getOrNull(SemanticsProperties.Role) != null && SemanticsActions.OnClick in it.config })
        assertEquals("{n}", fields().last().config[SemanticsProperties.EditableText].text)
        assertEquals("no field keeps the keyboard open", 0, focused())
    }
}
