package com.fileapex.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.bulletin.BulletinFileSet
import com.fileapex.data.bulletin.BulletinFileSets
import com.fileapex.data.note.NoteRecord
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.ui.explorer.ViewerBody
import com.fileapex.ui.theme.FileApexTheme
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The row of files posted together, drawn in every board style, and what the gallery shows of a file. */
class NotesSetRenderTest {
    private val colors = listOf(java.awt.Color.RED, java.awt.Color.GREEN, java.awt.Color.BLUE)

    private fun picture(color: java.awt.Color) = BufferedImage(90, 90, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply { this.color = color; fillRect(0, 0, 90, 90); dispose() }
    }

    private fun row(names: List<String>, caption: String = "") = BulletinFileSets.rows(names.mapIndexed { index, name ->
        NoteRecord(
            "s-$index", "mac", "Mac", if (index == 0) caption else "", epochMs = 1_000L + index, attachmentFileName = name,
            fileSet = BulletinFileSet("s", index, names.size)
        )
    }).single()

    private fun render(style: BulletinBoardStyle, row: NoteRecord, thumbs: List<ImageBitmap?>, dark: Boolean = true, single: ImageBitmap? = null, mouseAt: androidx.compose.ui.geometry.Offset? = null): org.jetbrains.skia.Bitmap {
        val scene = ImageComposeScene(width = 460, height = 260, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                Box(Modifier.background(if (dark) Color(0xFF101418) else Color.White).padding(16.dp)) {
                    NoteBubbleItem(
                        item = row, cardBg = if (dark) Color(0xFF2A2F36) else Color(0xFFEDEFF2), textColor = if (dark) Color.White else Color.Black,
                        subTextColor = Color.Gray, isCustomGlass = false, revealed = false, assembling = false, thumbnail = single,
                        setThumbnails = thumbs, style = style, onBubblePositioned = {}, onRevealedChange = {}, onCloseAnyReveal = {},
                        onDeleteClick = {}, onLockClick = {}, onOpenAttachment = {}
                    )
                }
            }
        }
        try {
            scene.render(0L)
            if (mouseAt != null) scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, mouseAt)
            for (frame in 1..28) scene.render(frame * 16_000_000L)
            return org.jetbrains.skia.Bitmap.makeFromImage(scene.render(500_000_000L))
        } finally {
            scene.close()
        }
    }

    private fun org.jetbrains.skia.Bitmap.shows(match: (r: Int, g: Int, b: Int) -> Boolean) = (0 until height).sumOf { y ->
        (0 until width).count { x -> getColor(x, y).let { match(it shr 16 and 255, it shr 8 and 255, it and 255) } }
    }

    @Test
    fun theFirstThreePicturesShowInEveryStyle() {
        val thumbs = colors.map { picture(it).toComposeImageBitmap() }
        val set = row(listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg", "e.jpg"), "Trip to the lake")
        for (style in BulletinBoardStyle.entries) for (dark in listOf(true, false)) {
            val image = render(style, set, thumbs, dark)
            val red = image.shows { r, g, b -> r > 200 && g < 60 && b < 60 }
            val green = image.shows { r, g, b -> g > 200 && r < 60 && b < 60 }
            val blue = image.shows { r, g, b -> b > 200 && r < 60 && g < 60 }
            assertTrue("$style red $red green $green blue $blue", red > 2_000 && green > 400 && blue > 400)
            assertTrue("$style: the first file lies on top", red > green && red > blue)
        }
    }

    private val opened = mutableListOf<Int>()

    /** The row lies at the bottom of a window, like the newest post; [fanTop] is where it starts. */
    private val fanTop = 480f

    private fun fan(names: List<String>, pictures: List<java.awt.Color>, act: ImageComposeScene.(frame: () -> org.jetbrains.skia.Bitmap) -> Unit) {
        val thumbs = pictures.map { picture(it).toComposeImageBitmap() }
        val scene = ImageComposeScene(width = 420, height = 600, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                Box(Modifier.padding(top = (fanTop - 8).dp)) { NoteSetFan(row(names), thumbs, enabled = true, textColor = Color.White) { opened += it } }
            }
        }
        var time = 0L
        val frame = {
            repeat(30) { time += 16_000_000L; scene.render(time) }
            org.jetbrains.skia.Bitmap.makeFromImage(scene.render(time))
        }
        try { frame(); scene.act(frame) } finally { scene.close() }
    }

    private fun ImageComposeScene.mouse(type: androidx.compose.ui.input.pointer.PointerEventType, x: Float, y: Float) =
        sendPointerEvent(type, androidx.compose.ui.geometry.Offset(x, y))

    @Test
    fun theCardUnderTheMouseIsShownLargeAndAClickOpensThatFile() = fan(listOf("a.jpg", "b.jpg", "c.jpg"), colors) { frame ->
        val green = { frame().shows { r, g, b -> r < 3 && g > 252 && b < 3 } }
        val atRest = green()
        mouse(androidx.compose.ui.input.pointer.PointerEventType.Move, 98f, fanTop + 50)
        val large = green()
        assertTrue("at rest $atRest, under the mouse $large, in its own colour", large > 40_000)
        mouse(androidx.compose.ui.input.pointer.PointerEventType.Press, 98f, fanTop + 50); frame()
        mouse(androidx.compose.ui.input.pointer.PointerEventType.Release, 98f, fanTop + 50)
        assertEquals("it stays while the mouse is there", large, green())
        assertEquals(listOf(1), opened)
        mouse(androidx.compose.ui.input.pointer.PointerEventType.Move, 410f, 10f)
        assertEquals("it goes when the mouse leaves", atRest, green())
    }

    @Test
    fun everyCardOfAnOrdinarySetIsThere() {
        val eight = (0 until 8).map { java.awt.Color(java.awt.Color.HSBtoRGB(it / 8f, 1f, 1f)) }
        for (count in listOf(4, 8)) fan((0 until count).map { "$it.jpg" }, eight.take(count)) { frame ->
            val image = frame()
            for (color in eight.take(count)) {
                val seen = image.shows { r, g, b -> kotlin.math.abs(r - color.red) < 8 && kotlin.math.abs(g - color.green) < 8 && kotlin.math.abs(b - color.blue) < 8 }
                assertTrue("$count cards, $color: $seen", seen > 400)
            }
        }
    }

    @Test
    fun theMouseFindsTheCardItSeesOnTop() {
        fun at(x: Float) = fanCardAt(x, card = 72f, step = 33f, count = 3)
        assertEquals(listOf(0, 0, 1, 1, 2, 2), listOf(at(0f), at(71f), at(73f), at(104f), at(106f), at(137f)))
        assertEquals(null, at(140f))
        assertEquals(null, at(-1f))
    }

    @Test
    fun picturesKeepTheirColoursUnderTheMouse() {
        val red = picture(colors[0]).toComposeImageBitmap()
        val single = NoteRecord("n", "mac", "Mac", "", epochMs = 1_000L, attachmentFileName = "a.jpg")
        val pure = { image: org.jetbrains.skia.Bitmap -> image.shows { r, g, b -> r > 252 && g < 3 && b < 3 } }
        for (at in listOf(60f to 60f, 60f to 24f).map { (x, y) -> androidx.compose.ui.geometry.Offset(x, y) }) {
            val seen = pure(render(BulletinBoardStyle.DEFAULT, single, emptyList(), single = red, mouseAt = at))
            assertTrue("one picture, mouse at $at: $seen", seen > 1_000)
            val set = pure(render(BulletinBoardStyle.DEFAULT, row(listOf("a.jpg", "b.jpg")), listOf(red, red), mouseAt = at))
            assertTrue("a set, mouse at $at: $set", set > 1_000)
        }
    }

    @Test
    fun theTailOfAnIphoneStyleBubbleLeavesTheTextAlone() {
        val shape = com.fileapex.ui.iosBubbleShape(isMine = false, density = 1f)
        val outline = shape.createOutline(androidx.compose.ui.geometry.Size(250f, 150f), androidx.compose.ui.unit.LayoutDirection.Ltr, Density(1f))
        val path = (outline as androidx.compose.ui.graphics.Outline.Generic).path
        val textArea = androidx.compose.ui.graphics.Path().apply { addRect(androidx.compose.ui.geometry.Rect(12f, 24f, 200f, 120f)) }
        val covered = androidx.compose.ui.graphics.Path().apply { op(textArea, path, androidx.compose.ui.graphics.PathOperation.Difference) }
        assertTrue(covered.isEmpty)
    }

    @Test
    fun filesWithoutAPictureStillDraw() {
        render(BulletinBoardStyle.DEFAULT, row(listOf("a.pdf", "b.zip")), emptyList())
    }

    @Test
    fun theGalleryShowsPicturesAndTextAndSaysWhenItCannot() = runBlocking {
        val dir = Files.createTempDirectory("fileapex-gallery").toFile()
        try {
            val jpg = File(dir, "a.png").also { ImageIO.write(picture(colors[0]), "png", it) }
            val txt = File(dir, "a.txt").apply { writeText("hello") }
            val zip = File(dir, "a.zip").apply { writeText("x") }
            val broken = File(dir, "b.jpg").apply { writeText("not a picture") }
            suspend fun body(file: File) = loadGalleryBody(file.name, file.absolutePath, file.length())
            assertTrue(body(jpg) is ViewerBody.Image)
            assertEquals(ViewerBody.Text("hello"), body(txt))
            assertEquals(ViewerBody.Unsupported, body(zip))
            assertEquals(ViewerBody.Unsupported, body(broken))
        } finally {
            dir.deleteRecursively()
        }
    }
}
