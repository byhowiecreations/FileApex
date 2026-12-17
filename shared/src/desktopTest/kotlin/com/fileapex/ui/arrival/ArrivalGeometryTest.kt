package com.fileapex.ui.arrival

import com.fileapex.data.settings.ArrivalEdge
import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalGeometryTest {
    private val mac = ScreenRect(0.0, 0.0, 1800.0, 1169.0)

    @Test
    fun theChipStartsAtTheTopCentreOfTheScreen() {
        val start = ArrivalGeometry.start(mac)
        assertEquals(900.0, start.x, 0.01)
        assertEquals(0.0, start.y, 8.0)
    }

    @Test
    fun theStartFollowsAScreenThatDoesNotStartAtZero() {
        val start = ArrivalGeometry.start(ScreenRect(1800.0, -200.0, 1000.0, 800.0))
        assertEquals(2300.0, start.x, 0.01)
        assertEquals(-200.0, start.y, 8.0)
    }

    @Test
    fun windowsAimsAtTheFirstDesktopIconCellInsideTheWorkArea() {
        val area = ScreenRect(0.0, 0.0, 1920.0, 1040.0)
        val target = ArrivalGeometry.windowsThisPcTarget(area)
        assertEquals(true, target.x in 20.0..120.0 && target.y in 20.0..120.0)
        val shifted = ArrivalGeometry.windowsThisPcTarget(ScreenRect(1920.0, 30.0, 1920.0, 1040.0))
        assertEquals(1920.0 + target.x, shifted.x, 0.01)
        assertEquals(30.0 + target.y, shifted.y, 0.01)
    }

    @Test
    fun thePathStartsAtTheStartAndEndsAtTheTarget() {
        val a = Pt(900.0, 0.0)
        val b = Pt(1200.0, 1100.0)
        assertEquals(a, ArrivalGeometry.point(a, b, 0f))
        assertEquals(b.x, ArrivalGeometry.point(a, b, 1f).x, 0.01)
        assertEquals(b.y, ArrivalGeometry.point(a, b, 1f).y, 0.01)
    }

    @Test
    fun thePathStaysBetweenTheTwoEndsVertically() {
        val a = Pt(900.0, 0.0)
        val b = Pt(100.0, 1100.0)
        for (i in 0..10) {
            val p = ArrivalGeometry.point(a, b, i / 10f)
            assertEquals(true, p.y in -0.01..1100.01)
        }
    }

    @Test
    fun theViewerTargetIsTheMiddleOfTheScreen() {
        val centre = ArrivalGeometry.viewerTarget(mac)
        assertEquals(900.0, centre.x, 0.01)
        assertEquals(true, centre.y in mac.height * 0.35..mac.height * 0.55)
        val shifted = ArrivalGeometry.viewerTarget(ScreenRect(1800.0, 100.0, 1000.0, 800.0))
        assertEquals(2300.0, shifted.x, 0.01)
    }

    @Test
    fun theCardNeverPassesTwentyPercentOfTheDisplayAtItsLargest() {
        for (screen in listOf(mac, ScreenRect(0.0, 0.0, 2560.0, 1440.0), ScreenRect(0.0, 0.0, 1024.0, 768.0), ScreenRect(0.0, 0.0, 900.0, 1600.0))) {
            val largest = ArrivalGeometry.cardSide(screen) * com.fileapex.ui.dnd.ChipMotion.TOWARD_MAX_SCALE
            assertEquals(true, largest <= 0.2 * minOf(screen.width, screen.height) + 0.5)
            assertEquals(true, largest >= 0.18 * minOf(screen.width, screen.height))
        }
    }

    @Test
    fun aSwayBowsThePathSidewaysEvenWhenBothEndsShareAnX() {
        val a = Pt(900.0, 0.0)
        val b = Pt(900.0, 500.0)
        assertEquals(900.0, ArrivalGeometry.point(a, b, 0.5f).x, 0.01)
        assertEquals(true, ArrivalGeometry.point(a, b, 0.5f, sway = 200.0).x > 950.0)
        assertEquals(900.0, ArrivalGeometry.point(a, b, 0f, sway = 200.0).x, 0.01)
        assertEquals(900.0, ArrivalGeometry.point(a, b, 1f, sway = 200.0).x, 0.01)
    }

    @Test
    fun edgeStartMatchesTopRightAndLeftScreenEdges() {
        val top = ArrivalGeometry.edgeStart(mac, ArrivalEdge.TopNotch)
        val right = ArrivalGeometry.edgeStart(mac, ArrivalEdge.RightEdge)
        val left = ArrivalGeometry.edgeStart(mac, ArrivalEdge.LeftEdge)

        assertEquals(900.0, top.x, 0.01)
        assertEquals(true, top.y < 20.0)

        assertEquals(true, right.x > mac.width - 20.0)
        assertEquals(true, right.y in mac.height * 0.25..mac.height * 0.55)

        assertEquals(true, left.x < 20.0)
        assertEquals(true, left.y in mac.height * 0.25..mac.height * 0.55)
    }

    @Test
    fun notchTuckEndsAtTopCentreNotch() {
        val target = ArrivalGeometry.notchTuckTarget(mac)
        assertEquals(900.0, target.x, 0.01)
        assertEquals(true, target.y < 24.0)
    }

    @Test
    fun hyperdriveExitAimsPastTopRightCornerOfScreen() {
        val exit = ArrivalGeometry.hyperdriveExitTarget(mac, side = 200)
        assertEquals(true, exit.x > mac.x + mac.width)
        assertEquals(true, exit.y < mac.y)
    }

    @Test
    fun lightFieldForcesSideEdgeEvenWhenTopNotchIsStored() {
        assertEquals(ArrivalEdge.RightEdge, ArrivalTargets.effectiveEdge(com.fileapex.data.settings.ArrivalStyle.LightField, ArrivalEdge.TopNotch))
        assertEquals(ArrivalEdge.LeftEdge, ArrivalTargets.effectiveEdge(com.fileapex.data.settings.ArrivalStyle.LightField, ArrivalEdge.LeftEdge))
        assertEquals(ArrivalEdge.TopNotch, ArrivalTargets.effectiveEdge(com.fileapex.data.settings.ArrivalStyle.DropIn, ArrivalEdge.RightEdge))
        assertEquals(ArrivalEdge.RightEdge, ArrivalTargets.effectiveEdge(com.fileapex.data.settings.ArrivalStyle.OrbitalSlingshot, ArrivalEdge.RightEdge))
    }
}
