package com.fileapex.ui.arrival

import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.ui.dnd.ChipMotion

data class Pt(val x: Double, val y: Double)

data class ScreenRect(val x: Double, val y: Double, val width: Double, val height: Double)

/** Where the arrival chip starts, ends and which way it travels. Pure maths, tested without a screen. */
object ArrivalGeometry {
    private const val MAX_CARD_FRACTION = 0.2
    private const val VIEWER_HEIGHT_FRACTION = 0.45
    private const val SIDE_EDGE_HEIGHT_FRACTION = 0.38
    private const val WINDOWS_FIRST_ICON_X = 38.0
    private const val WINDOWS_FIRST_ICON_Y = 40.0
    private const val START_INSET = 6.0

    /** Top centre of the screen: where the notch or the webcam sits. */
    fun start(screen: ScreenRect): Pt = Pt(screen.x + screen.width / 2, screen.y + START_INSET)

    /** Entry point for the chosen screen edge. */
    fun edgeStart(screen: ScreenRect, edge: ArrivalEdge): Pt = when (edge) {
        ArrivalEdge.TopNotch -> start(screen)
        ArrivalEdge.RightEdge -> Pt(screen.x + screen.width - START_INSET, screen.y + screen.height * SIDE_EDGE_HEIGHT_FRACTION)
        ArrivalEdge.LeftEdge -> Pt(screen.x + START_INSET, screen.y + screen.height * SIDE_EDGE_HEIGHT_FRACTION)
    }

    /** Where the toward-the-viewer card comes to rest: the middle of the screen, a little above centre. */
    fun viewerTarget(screen: ScreenRect): Pt = Pt(screen.x + screen.width / 2, screen.y + screen.height * VIEWER_HEIGHT_FRACTION)

    /** Top-centre notch landing point for the NotchTuck style. */
    fun notchTuckTarget(screen: ScreenRect): Pt = Pt(screen.x + screen.width / 2, screen.y + START_INSET + 6.0)

    /** Short drop target for the Minimal style. */
    fun minimalTarget(screen: ScreenRect, edge: ArrivalEdge): Pt = when (edge) {
        ArrivalEdge.TopNotch -> Pt(screen.x + screen.width / 2, screen.y + 110.0)
        ArrivalEdge.RightEdge -> Pt(screen.x + screen.width - 140.0, screen.y + screen.height * SIDE_EDGE_HEIGHT_FRACTION)
        ArrivalEdge.LeftEdge -> Pt(screen.x + 140.0, screen.y + screen.height * SIDE_EDGE_HEIGHT_FRACTION)
    }

    /** The card's side at scale 1, chosen so its largest moment is exactly 20% of the display's shorter side. */
    fun cardSide(screen: ScreenRect): Int =
        (minOf(screen.width, screen.height) * MAX_CARD_FRACTION / ChipMotion.TOWARD_MAX_SCALE).toInt().coerceAtLeast(1)

    /** The first desktop icon cell, where This PC usually sits. The JVM reports screen units already divided by the DPI factor, as the icon grid is. */
    fun windowsThisPcTarget(workArea: ScreenRect): Pt =
        Pt(workArea.x + WINDOWS_FIRST_ICON_X, workArea.y + WINDOWS_FIRST_ICON_Y)

    /** Top-right off-screen warp point for the hyperdrive exit. */
    fun hyperdriveExitTarget(screen: ScreenRect, side: Int): Pt =
        Pt(screen.x + screen.width + side * 0.9, screen.y - side * 0.45)

    /** Resolves card centre across both entry travel and anticipation/hyperdrive or orbital-loop exit travel. */
    fun positionWithExit(
        start: Pt,
        target: Pt,
        exitTarget: Pt,
        travel: Float,
        exitTravel: Float,
        sway: Double = 0.0,
        exitArc: Float = 0f
    ): Pt {
        if (exitTravel == 0f) return point(start, target, travel, sway)
        val dx = exitTarget.x - target.x
        val dy = exitTarget.y - target.y
        return Pt(target.x + dx * exitTravel - sway * exitArc, target.y + dy * exitTravel)
    }

    /** A gentle curve from [a] to [b]: the middle bows sideways, by [sway] more when given, so the chip drifts instead of sliding on a rail. */
    fun point(a: Pt, b: Pt, travel: Float, sway: Double = 0.0): Pt {
        val t = travel.coerceIn(0f, 1f).toDouble()
        val control = Pt((a.x + b.x) / 2 + (b.x - a.x) * 0.15 + sway, a.y + (b.y - a.y) * 0.3)
        val u = 1 - t
        return Pt(u * u * a.x + 2 * u * t * control.x + t * t * b.x, u * u * a.y + 2 * u * t * control.y + t * t * b.y)
    }
}
