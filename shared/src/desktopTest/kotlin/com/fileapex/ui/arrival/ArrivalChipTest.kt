package com.fileapex.ui.arrival

import com.fileapex.ui.dnd.ChipMotion
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalChipTest {
    private val side = 200
    private val pose = ChipMotion.Pose(0f, 1f, 1f, 0f)

    @Test
    fun oneFileShowsItsNameAndSeveralShowACount() {
        assertEquals("photo.jpg", ArrivalChip.label(listOf("photo.jpg")))
        assertEquals("3 files", ArrivalChip.label(listOf("a", "b", "c")))
        assertEquals("", ArrivalChip.label(emptyList()))
    }

    @Test
    fun aVisibleCardPaintsPixelsAndAnInvisibleOneDoesNot() {
        assertTrue(opaquePixels(render(content("report.pdf"), pose)) > 5_000)
        assertEquals(0, opaquePixels(render(content("report.pdf"), pose.copy(alpha = 0f))))
    }

    @Test
    fun aSmallerCardCoversFewerPixels() {
        assertTrue(opaquePixels(render(content("report.pdf"), pose.copy(scale = 0.4f))) < opaquePixels(render(content("report.pdf"), pose)))
    }

    @Test
    fun theRealThumbnailIsWhatTheCardShows() {
        val red = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).also { image ->
            val g = image.createGraphics()
            g.color = Color(220, 20, 20)
            g.fillRect(0, 0, 64, 64)
            g.dispose()
        }
        val image = render(content("photo.jpg", thumbnail = red), pose)
        val middle = ArrivalChip.boxSize(side) / 2
        val centre = Color(image.getRGB(middle, middle - 20), true)
        assertTrue("centre should be the thumbnail red, was $centre", centre.red > 180 && centre.green < 80 && centre.blue < 80)
    }

    @Test
    fun severalFilesShowAStackThatCoversMoreThanOne() {
        val one = opaquePixels(render(content("a.jpg", count = 1), pose))
        val many = opaquePixels(render(content("3 files", count = 3), pose))
        assertTrue(many > one)
    }

    @Test
    fun aFileWithoutAThumbnailShowsItsExtension() {
        assertEquals("PDF", ArrivalChip.extensionBadge("Report.final.pdf"))
        assertEquals("FILE", ArrivalChip.extensionBadge("README"))
        assertEquals("GZ", ArrivalChip.extensionBadge("backup.tar.gz"))
        assertEquals("JPEG", ArrivalChip.extensionBadge("a.jpeg"))
        assertEquals("ABCD", ArrivalChip.extensionBadge("a.abcdefg"))
    }

    @Test
    fun previewFramesAreWrittenWhenAFolderIsGiven() {
        val dir = System.getenv("ARRIVAL_PREVIEW_DIR")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        dir.mkdirs()
        val photo = BufferedImage(160, 120, BufferedImage.TYPE_INT_ARGB).also { image ->
            val g = image.createGraphics()
            g.paint = java.awt.GradientPaint(0f, 0f, Color(255, 140, 60), 160f, 120f, Color(40, 90, 200))
            g.fillRect(0, 0, 160, 120)
            g.dispose()
        }
        listOf(0.0f, 0.1f, 0.3f, 0.5f, 0.72f, 0.9f).forEachIndexed { i, p ->
            ImageIO.write(render(content("holiday.jpg", thumbnail = photo), ChipMotion.towardViewer(p)), "png", File(dir, "card_$i.png"))
        }
    }

    private fun content(label: String, thumbnail: BufferedImage? = null, count: Int = 1) =
        ArrivalChip.Content(label = label, thumbnail = thumbnail, count = count)

    private fun render(content: ArrivalChip.Content, pose: ChipMotion.Pose): BufferedImage {
        val box = ArrivalChip.boxSize(side)
        val image = BufferedImage(box, box, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        ArrivalChip.paint(g, content, pose, side)
        g.dispose()
        return image
    }

    private fun opaquePixels(image: BufferedImage): Int {
        var count = 0
        for (y in 0 until image.height) for (x in 0 until image.width) if ((image.getRGB(x, y) ushr 24) > 16) count++
        return count
    }

    @Test
    fun aThumbnailKeepsItsOwnShapeInsideTheCard() {
        assertEquals(100 to 50, ArrivalChip.fitSize(200, 100, 100))
        assertEquals(25 to 100, ArrivalChip.fitSize(50, 200, 100))
        assertEquals(100 to 100, ArrivalChip.fitSize(64, 64, 100))
    }

    @Test
    fun aWideThumbnailCoversLessThanASquareOne() {
        val wide = BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { color = Color.RED; fillRect(0, 0, 200, 100); dispose() } }
        val square = BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB).also { it.createGraphics().apply { color = Color.RED; fillRect(0, 0, 100, 100); dispose() } }
        assertTrue(opaquePixels(render(content("w.jpg", thumbnail = wide), pose)) < opaquePixels(render(content("s.jpg", thumbnail = square), pose)))
    }
}
