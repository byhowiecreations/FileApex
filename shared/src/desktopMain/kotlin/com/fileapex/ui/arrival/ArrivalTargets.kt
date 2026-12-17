package com.fileapex.ui.arrival

import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.data.settings.ArrivalStyle
import com.fileapex.platform.DesktopPlatformPaths
import java.awt.GraphicsEnvironment

/** Finds where the arrival card starts, lands, and where the portal light-field anchors on this computer. */
internal object ArrivalTargets {
    private const val SWAY_FRACTION = 0.08
    private const val NOTCH_OVERLAY_WIDTH = 560.0
    private const val NOTCH_OVERLAY_HEIGHT = 210.0

    class Route(
        val screen: ScreenRect,
        val overlayBounds: ScreenRect,
        val start: Pt,
        val target: Pt,
        val exitTarget: Pt,
        val portalOrigin: Pt,
        val side: Int,
        val style: ArrivalStyle,
        val edge: ArrivalEdge,
        val sway: Double,
        val fullScreenLayer: Boolean
    )

    /** Enforces per-style edge rules: Light-field enters from Left/Right; DropIn, WarpDissolve, and NotchIsland enter from Top; Orbital allows Top/Left/Right. */
    fun effectiveEdge(style: ArrivalStyle, preferred: ArrivalEdge): ArrivalEdge = when (style) {
        ArrivalStyle.LightField -> if (preferred == ArrivalEdge.LeftEdge) ArrivalEdge.LeftEdge else ArrivalEdge.RightEdge
        ArrivalStyle.DropIn, ArrivalStyle.WarpDissolve, ArrivalStyle.NotchIsland -> ArrivalEdge.TopNotch
        else -> preferred
    }

    fun resolve(style: ArrivalStyle = ArrivalStyle.NotchIsland, edge: ArrivalEdge = ArrivalEdge.TopNotch): Route {
        val device = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
        val bounds = device.defaultConfiguration.bounds
        val screen = ScreenRect(bounds.x.toDouble(), bounds.y.toDouble(), bounds.width.toDouble(), bounds.height.toDouble())
        val resolvedEdge = effectiveEdge(style, edge)
        val side = ArrivalGeometry.cardSide(screen)
        val start = ArrivalGeometry.edgeStart(screen, resolvedEdge)
        val exitTarget = when (style) {
            ArrivalStyle.LightField -> if (resolvedEdge == ArrivalEdge.RightEdge) {
                Pt(screen.x - side * 0.9, screen.y - side * 0.45)
            } else {
                ArrivalGeometry.hyperdriveExitTarget(screen, side)
            }
            ArrivalStyle.OrbitalSlingshot -> ArrivalGeometry.start(screen)
            else -> ArrivalGeometry.hyperdriveExitTarget(screen, side)
        }
        val fullScreen = DesktopPlatformPaths.isMacOs() || DesktopPlatformPaths.isWindows()
        return when (style) {
            ArrivalStyle.NotchIsland -> {
                val notch = ArrivalGeometry.start(screen)
                val w = minOf(NOTCH_OVERLAY_WIDTH, screen.width)
                val h = minOf(NOTCH_OVERLAY_HEIGHT, screen.height)
                val compactBounds = ScreenRect(screen.x + (screen.width - w) / 2.0, screen.y, w, h)
                Route(
                    screen = screen,
                    overlayBounds = compactBounds,
                    start = notch,
                    target = notch,
                    exitTarget = notch,
                    portalOrigin = notch,
                    side = side,
                    style = style,
                    edge = ArrivalEdge.TopNotch,
                    sway = 0.0,
                    fullScreenLayer = fullScreen
                )
            }
            ArrivalStyle.DropIn, ArrivalStyle.LightField, ArrivalStyle.WarpDissolve -> Route(
                screen = screen,
                overlayBounds = screen,
                start = start,
                target = ArrivalGeometry.viewerTarget(screen),
                exitTarget = exitTarget,
                portalOrigin = start,
                side = side,
                style = style,
                edge = resolvedEdge,
                sway = if (resolvedEdge == ArrivalEdge.TopNotch) screen.width * SWAY_FRACTION else 0.0,
                fullScreenLayer = fullScreen
            )
            ArrivalStyle.OrbitalSlingshot -> Route(
                screen = screen,
                overlayBounds = screen,
                start = start,
                target = ArrivalGeometry.viewerTarget(screen),
                exitTarget = start,
                portalOrigin = start,
                side = side,
                style = style,
                edge = resolvedEdge,
                sway = if (resolvedEdge == ArrivalEdge.RightEdge) screen.width * 0.24 else -screen.width * 0.28,
                fullScreenLayer = fullScreen
            )
            ArrivalStyle.NotchTuck -> {
                val tuckStart = if (resolvedEdge == ArrivalEdge.TopNotch) {
                    ArrivalGeometry.edgeStart(screen, ArrivalEdge.RightEdge)
                } else {
                    start
                }
                val notch = ArrivalGeometry.notchTuckTarget(screen)
                Route(
                    screen = screen,
                    overlayBounds = screen,
                    start = tuckStart,
                    target = notch,
                    exitTarget = notch,
                    portalOrigin = notch,
                    side = side,
                    style = style,
                    edge = if (resolvedEdge == ArrivalEdge.TopNotch) ArrivalEdge.RightEdge else resolvedEdge,
                    sway = 0.0,
                    fullScreenLayer = fullScreen
                )
            }
            ArrivalStyle.Minimal -> Route(
                screen = screen,
                overlayBounds = screen,
                start = start,
                target = ArrivalGeometry.minimalTarget(screen, resolvedEdge),
                exitTarget = ArrivalGeometry.minimalTarget(screen, resolvedEdge),
                portalOrigin = start,
                side = (side * 0.78).toInt().coerceAtLeast(80),
                style = style,
                edge = resolvedEdge,
                sway = 0.0,
                fullScreenLayer = fullScreen
            )
        }
    }
}
