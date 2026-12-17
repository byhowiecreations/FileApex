package com.fileapex.ui.arrival

import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.ui.dnd.TransferMotion
import java.awt.Color
import java.awt.image.BufferedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkiaArrivalRendererTest {
    private val width = 640
    private val height = 420
    private val side = 140
    private val origin = Pt(320.0, 8.0)
    private val center = Pt(320.0, 200.0)

    @Test
    fun invisiblePoseProducesTransparentFrame() {
        val zeroPose = TransferMotion.TransferPose(0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        val img = SkiaArrivalRenderer.renderFrame(
            width = width,
            height = height,
            content = ArrivalChip.Content("photo.jpg", null, 1),
            pose = zeroPose,
            cardCenter = center,
            portalOrigin = origin,
            side = side
        )
        assertEquals(0, visiblePixels(img))
    }

    @Test
    fun lightFieldPoseRendersCardAndPortalBloom() {
        val entryPose = TransferMotion.lightFieldArrival(0.14f, ArrivalEdge.TopNotch)
        val settlePose = TransferMotion.lightFieldArrival(0.58f, ArrivalEdge.TopNotch)

        val entryImg = SkiaArrivalRenderer.renderFrame(
            width = width,
            height = height,
            content = ArrivalChip.Content("photo.jpg", sampleThumb(), 1),
            pose = entryPose,
            cardCenter = Pt(320.0, 90.0),
            portalOrigin = origin,
            side = side
        )
        val settleImg = SkiaArrivalRenderer.renderFrame(
            width = width,
            height = height,
            content = ArrivalChip.Content("photo.jpg", sampleThumb(), 1),
            pose = settlePose,
            cardCenter = center,
            portalOrigin = origin,
            side = side
        )
        assertTrue(visiblePixels(entryImg) > 2_000)
        assertTrue(visiblePixels(settleImg) > 8_000)
    }

    @Test
    fun multiFileStackCoversMorePixelsThanSingleFile() {
        val settlePose = TransferMotion.lightFieldArrival(0.58f, ArrivalEdge.TopNotch)
        val one = SkiaArrivalRenderer.renderFrame(
            width, height, ArrivalChip.Content("a.pdf", null, 1), settlePose, center, origin, side
        )
        val many = SkiaArrivalRenderer.renderFrame(
            width, height, ArrivalChip.Content("3 files", null, 3), settlePose, center, origin, side
        )
        assertTrue(visiblePixels(many) > visiblePixels(one))
    }

    @Test
    fun incomingAuraPaintsBezelLight() {
        val img = SkiaArrivalRenderer.renderIncomingAura(width, height, origin, intensity = 0.7f)
        assertTrue(visiblePixels(img) > 1_000)
    }

    @Test
    fun captionPillRendersBrightFilenameTextBelowCard() {
        val settlePose = TransferMotion.lightFieldArrival(0.58f, ArrivalEdge.TopNotch)
        val img = SkiaArrivalRenderer.renderFrame(
            width = width,
            height = height,
            content = ArrivalChip.Content("NASM2013-03210.jpg", sampleThumb(), 1),
            pose = settlePose,
            cardCenter = center,
            portalOrigin = origin,
            side = side
        )
        // Caption pill sits below the thumbnail (center.y + h/2 + side*0.08); count bright text pixels across a wide band.
        var brightPixels = 0
        var minX = width
        var maxX = 0
        for (y in (center.y.toInt() + 45) until (center.y.toInt() + 95)) {
            for (x in 180 until 460) {
                val argb = img.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                if (a > 180 && r > 180 && g > 180 && b > 180) {
                    brightPixels++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
            }
        }
        assertTrue("expected readable filename glyphs in caption pill, got $brightPixels px", brightPixels > 60)
        assertTrue("expected filename width > 60px, got ${maxX - minX}", maxX - minX > 60)
    }

    @Test
    fun warpDissolveRendersLuminousSparksEvenAfterCardFades() {
        val pose = TransferMotion.warpDissolveArrival(0.90f, ArrivalEdge.TopNotch)
        val img = SkiaArrivalRenderer.renderFrame(
            width = width,
            height = height,
            content = ArrivalChip.Content("photo.jpg", sampleThumb(), 1),
            pose = pose,
            cardCenter = center,
            portalOrigin = origin,
            side = side
        )
        assertTrue(visiblePixels(img) > 400)
    }

    @Test
    fun notchIslandRendersTallCardPillBelowPhysicalNotch() {
        val pose = TransferMotion.notchIslandArrival(0.50f)
        val img = SkiaArrivalRenderer.renderNotchIsland(
            width = width,
            height = height,
            content = ArrivalChip.Content("report.pdf", sampleThumb(), 1),
            pose = pose,
            portalOrigin = origin,
            side = side,
            senderSubtitle = "Moto Signature"
        )
        assertTrue(visiblePixels(img) > 15_000)
        // Must extend well below a 38px MacBook notch into y=95..115
        var lowRowPixels = 0
        for (x in 220 until 420) {
            if ((img.getRGB(x, 102) ushr 24) > 150) lowRowPixels++
        }
        assertTrue("expected notch island to peek down past y=102, got $lowRowPixels px", lowRowPixels > 120)
    }

    private fun sampleThumb(): BufferedImage = BufferedImage(96, 64, BufferedImage.TYPE_INT_ARGB).also { bmp ->
        val g = bmp.createGraphics()
        g.color = Color(60, 150, 230)
        g.fillRect(0, 0, 96, 64)
        g.dispose()
    }

    private fun visiblePixels(img: BufferedImage): Int {
        var count = 0
        for (y in 0 until img.height) {
            for (x in 0 until img.width) {
                if ((img.getRGB(x, y) ushr 24) > 8) count++
            }
        }
        return count
    }
}
