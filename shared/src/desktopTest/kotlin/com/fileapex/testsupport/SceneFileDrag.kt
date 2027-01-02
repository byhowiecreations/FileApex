package com.fileapex.testsupport

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneDragAndDropNode
import java.awt.Point
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DropTargetContext
import java.awt.dnd.DropTargetDropEvent
import java.io.File

/**
 * Drives a file drag through a headless scene's own drop dispatch. AWT refuses to make a drop target without a
 * screen, so the native event is allocated without running its constructor, and the scene's drop node and the
 * event's constructor, which Compose keeps to itself, are reached by reflection.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SceneFileDrag(scene: ImageComposeScene, private val dragged: Transferable) {
    constructor(scene: ImageComposeScene, files: List<File>) : this(scene, FileList(files))

    private val node: ComposeSceneDragAndDropNode = run {
        val inner = ImageComposeScene::class.java.getDeclaredField("scene").apply { isAccessible = true }.get(scene)
        ComposeScene::class.java.getMethod("getRootDragAndDropNode").invoke(inner) as ComposeSceneDragAndDropNode
    }

    fun start() {
        val event = eventAt(Offset(-1f, -1f))
        node.acceptDragAndDropTransfer(event)
        node.onStarted(event)
        node.onEntered(event)
    }

    fun moveTo(position: Offset) = node.onMoved(eventAt(position))

    fun leave() {
        val event = eventAt(Offset(-1f, -1f))
        node.onExited(event)
        node.onEnded(event)
    }

    fun dropAt(position: Offset): Boolean {
        val event = eventAt(position)
        return node.onDrop(event).also { node.onEnded(event) }
    }

    private fun eventAt(position: Offset): DragAndDropEvent {
        val native = unsafe.allocateInstance(FakeDrop::class.java) as FakeDrop
        native.dragged = dragged
        native.at = Point(position.x.toInt(), position.y.toInt())
        val constructor = DragAndDropEvent::class.java.declaredConstructors.first { it.parameterCount == 3 }.apply { isAccessible = true }
        val packed = (position.x.toRawBits().toLong() shl 32) or (position.y.toRawBits().toLong() and 0xFFFFFFFFL)
        return constructor.newInstance(DragAndDropTransferAction.Copy, native, packed) as DragAndDropEvent
    }

    private class FakeDrop(context: DropTargetContext) : DropTargetDropEvent(context, Point(), 1, 1) {
        var dragged: Transferable? = null
        var at = Point()
        override fun getLocation(): Point = at
        override fun getTransferable(): Transferable = checkNotNull(dragged)
    }

    private class FileList(private val files: List<File>) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: DataFlavor): Any = files
    }

    private companion object {
        val unsafe: sun.misc.Unsafe =
            sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
    }
}
