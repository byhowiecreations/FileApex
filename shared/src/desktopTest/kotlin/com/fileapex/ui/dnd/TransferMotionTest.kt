package com.fileapex.ui.dnd

import com.fileapex.data.settings.ArrivalEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TransferMotionTest {
    @Test
    fun launchDurationScalesWithSpeedAndClamps() {
        val slow = TransferMotion.launchDurationMs(0f)
        val medium = TransferMotion.launchDurationMs(1_400f)
        val fast = TransferMotion.launchDurationMs(9_000f)
        assertTrue(slow >= medium)
        assertTrue(medium >= fast)
        assertTrue(fast >= TransferMotion.LAUNCH_MIN_MS)
        assertTrue(slow <= TransferMotion.LAUNCH_MAX_MS)
    }

    @Test
    fun launchStartsSolidUnderFingerPitchesForwardAndTriggersPortalRipple() {
        val start = TransferMotion.launch(0f)
        val mid = TransferMotion.launch(0.5f)
        val impact = TransferMotion.launch(0.75f)
        val end = TransferMotion.launch(1f)

        assertEquals(0f, start.travel, 0.001f)
        assertEquals(1f, start.alpha, 0.001f)
        assertEquals(1f, start.scale, 0.001f)
        assertEquals(0f, start.rippleProgress, 0.001f)

        assertTrue(mid.travel in 0.2f..0.85f)
        assertTrue(abs(mid.rotXDeg) > 5f)
        assertTrue(impact.portalGlow > 0.4f)
        assertTrue(impact.rippleProgress > 0f)

        assertEquals(1f, end.travel, 0.001f)
        assertEquals(0f, end.alpha, 0.001f)
        assertEquals(1f, end.rippleProgress, 0.001f)
    }

    @Test
    fun lightFieldArrivalBloomsAtEntryUnfoldsIn3DAndNeverExceedsMaxScale() {
        val start = TransferMotion.lightFieldArrival(0f, ArrivalEdge.TopNotch)
        val entry = TransferMotion.lightFieldArrival(0.12f, ArrivalEdge.TopNotch)
        val settle = TransferMotion.lightFieldArrival(0.58f, ArrivalEdge.TopNotch)
        val end = TransferMotion.lightFieldArrival(1f, ArrivalEdge.TopNotch)

        assertEquals(0f, start.alpha, 0.001f)
        assertTrue(entry.portalGlow > 0.5f)
        assertTrue(entry.rippleProgress > 0f)
        assertTrue(abs(entry.rotXDeg) > 10f)

        assertEquals(1f, settle.alpha, 0.001f)
        assertTrue(settle.scale >= 0.95f)
        assertTrue(abs(settle.rotXDeg) < 2f)
        assertTrue(settle.sheenProgress in 0.05f..0.95f)

        assertEquals(0f, end.alpha, 0.001f)
        assertEquals(0f, end.portalGlow, 0.001f)

        var p = 0f
        while (p <= 1f) {
            val pose = TransferMotion.lightFieldArrival(p, ArrivalEdge.TopNotch)
            assertTrue("scale exceeded max at $p: ${pose.scale}", pose.scale <= TransferMotion.MAX_SCALE + 0.001f)
            assertTrue("alpha out of bounds at $p", pose.alpha in 0f..1f)
            assertTrue("portalGlow out of bounds at $p", pose.portalGlow in 0f..1f)
            p += 0.01f
        }
    }

    @Test
    fun sideEdgeLightFieldUsesOppositeYawDirections() {
        val fromLeft = TransferMotion.lightFieldArrival(0.12f, ArrivalEdge.LeftEdge)
        val fromRight = TransferMotion.lightFieldArrival(0.12f, ArrivalEdge.RightEdge)
        assertTrue(fromLeft.rotYDeg > 10f)
        assertTrue(fromRight.rotYDeg < -10f)
    }

    @Test
    fun notchTuckGlidesShrinksAndFlashesNotchOnLanding() {
        val start = TransferMotion.notchTuckArrival(0f, ArrivalEdge.RightEdge)
        val glide = TransferMotion.notchTuckArrival(0.45f, ArrivalEdge.RightEdge)
        val landing = TransferMotion.notchTuckArrival(0.78f, ArrivalEdge.RightEdge)
        val end = TransferMotion.notchTuckArrival(1f, ArrivalEdge.RightEdge)

        assertEquals(0f, start.travel, 0.001f)
        assertTrue(glide.travel in 0.3f..0.85f)
        assertTrue(glide.scale > landing.scale)
        assertTrue(landing.portalGlow > 0.6f)
        assertTrue(landing.rippleProgress > 0f)
        assertEquals(0f, end.alpha, 0.001f)
        assertEquals(0f, end.portalGlow, 0.001f)
    }

    @Test
    fun reducedMotionDisablesTravelTiltAndRipples() {
        val launch = TransferMotion.launch(0.5f, reducedMotion = true)
        val arrival = TransferMotion.lightFieldArrival(0.5f, ArrivalEdge.TopNotch, reducedMotion = true)
        val tuck = TransferMotion.notchTuckArrival(0.5f, ArrivalEdge.RightEdge, reducedMotion = true)

        listOf(launch, arrival, tuck).forEach { pose ->
            assertEquals(0f, pose.travel, 0.001f)
            assertEquals(0f, pose.rotXDeg, 0.001f)
            assertEquals(0f, pose.rotYDeg, 0.001f)
            assertEquals(0f, pose.rotZDeg, 0.001f)
            assertEquals(0f, pose.rippleProgress, 0.001f)
            assertEquals(1f, pose.scale, 0.001f)
        }
    }

    @Test
    fun progressOutsideUnitRangeIsClamped() {
        assertEquals(TransferMotion.launch(0f), TransferMotion.launch(-2f))
        assertEquals(TransferMotion.launch(1f), TransferMotion.launch(3f))
        assertEquals(
            TransferMotion.lightFieldArrival(0f, ArrivalEdge.TopNotch),
            TransferMotion.lightFieldArrival(-1f, ArrivalEdge.TopNotch)
        )
        assertEquals(
            TransferMotion.lightFieldArrival(1f, ArrivalEdge.TopNotch),
            TransferMotion.lightFieldArrival(4f, ArrivalEdge.TopNotch)
        )
    }

    @Test
    fun lightFieldArrivalPullsBackThenKicksIntoHyperdriveExit() {
        val hold = TransferMotion.lightFieldArrival(0.55f, ArrivalEdge.TopNotch)
        val anticipation = TransferMotion.lightFieldArrival(0.72f, ArrivalEdge.TopNotch)
        val hyperdriveMid = TransferMotion.lightFieldArrival(0.88f, ArrivalEdge.TopNotch)
        val end = TransferMotion.lightFieldArrival(1f, ArrivalEdge.TopNotch)

        assertEquals(0f, hold.exitTravel, 0.001f)
        assertEquals(0f, hold.warpIntensity, 0.001f)
        assertTrue("expected anticipation pullback < 0, got ${anticipation.exitTravel}", anticipation.exitTravel < 0f)
        assertTrue("expected hyperdrive exit travel > 0.15, got ${hyperdriveMid.exitTravel}", hyperdriveMid.exitTravel > 0.15f)
        assertTrue("expected hyperdrive warp intensity > 0.5, got ${hyperdriveMid.warpIntensity}", hyperdriveMid.warpIntensity > 0.5f)
        assertEquals(1f, end.exitTravel, 0.001f)
        assertEquals(0f, end.alpha, 0.001f)
    }

    @Test
    fun reducedMotionDisablesHyperdriveExitAndWarp() {
        val pose = TransferMotion.lightFieldArrival(0.88f, ArrivalEdge.TopNotch, reducedMotion = true)
        assertEquals(0f, pose.exitTravel, 0.001f)
        assertEquals(0f, pose.warpIntensity, 0.001f)
    }

    @Test
    fun dropInZoomsToViewerAndFadesWithoutHyperdrive() {
        val hold = TransferMotion.dropInArrival(0.55f, ArrivalEdge.TopNotch)
        val fade = TransferMotion.dropInArrival(0.90f, ArrivalEdge.TopNotch)
        assertEquals(1f, hold.alpha, 0.001f)
        assertEquals(0f, fade.exitTravel, 0.001f)
        assertEquals(0f, fade.warpIntensity, 0.001f)
        assertTrue(fade.alpha < 0.8f)
    }

    @Test
    fun warpDissolveHoldsThenRampsDissolveParticlesToOne() {
        val hold = TransferMotion.warpDissolveArrival(0.50f, ArrivalEdge.TopNotch)
        val midDissolve = TransferMotion.warpDissolveArrival(0.82f, ArrivalEdge.TopNotch)
        val end = TransferMotion.warpDissolveArrival(1f, ArrivalEdge.TopNotch)
        assertEquals(0f, hold.dissolveProgress, 0.001f)
        assertTrue(midDissolve.dissolveProgress in 0.25f..0.85f)
        assertTrue(midDissolve.alpha < 0.8f)
        assertEquals(1f, end.dissolveProgress, 0.001f)
        assertEquals(0f, end.alpha, 0.001f)
    }

    @Test
    fun orbitalSlingshotEntersWith3DFlipAndExitsOutOppositeSide() {
        val entry = TransferMotion.orbitalSlingshotArrival(0.18f, ArrivalEdge.TopNotch)
        val center = TransferMotion.orbitalSlingshotArrival(0.55f, ArrivalEdge.TopNotch)
        val exit = TransferMotion.orbitalSlingshotArrival(0.88f, ArrivalEdge.TopNotch)
        assertTrue(abs(entry.rotYDeg) > 15f)
        assertEquals(1f, center.alpha, 0.001f)
        assertEquals(0f, center.exitTravel, 0.001f)
        assertTrue(exit.exitTravel > 0.2f)
    }

    @Test
    fun notchIslandExpandsHoldsThenTucksBackUp() {
        val start = TransferMotion.notchIslandArrival(0f)
        val open = TransferMotion.notchIslandArrival(0.50f)
        val end = TransferMotion.notchIslandArrival(1f)
        assertEquals(0f, start.islandExpand, 0.001f)
        assertEquals(1f, open.islandExpand, 0.001f)
        assertEquals(1f, open.alpha, 0.001f)
        assertEquals(0f, end.islandExpand, 0.001f)
        assertEquals(0f, end.alpha, 0.001f)
    }
}
