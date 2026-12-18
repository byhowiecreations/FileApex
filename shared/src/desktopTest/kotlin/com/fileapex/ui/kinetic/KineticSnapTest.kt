package com.fileapex.ui.kinetic

import androidx.compose.ui.geometry.Offset
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KineticSnapTest {
    private val hub = Offset(500f, 400f)
    private val threshold = 12f

    @Test
    fun farFromEverythingStaysWhereItIs() {
        val raw = Offset(333f, 111f)
        val result = KineticSnap.snap(raw, hub, listOf(Offset(700f, 600f)), threshold)
        assertEquals(raw, result.position)
        assertTrue(result.guides.isEmpty())
    }

    @Test
    fun snapsToTheHubCentreLines() {
        val result = KineticSnap.snap(Offset(505f, 120f), hub, emptyList(), threshold)
        assertEquals(500f, result.position.x, 0.001f)
        assertEquals(120f, result.position.y, 0.001f)
        assertEquals(listOf<KineticGuide>(KineticGuide.Vertical(500f)), result.guides)

        val horizontal = KineticSnap.snap(Offset(90f, 395f), hub, emptyList(), threshold)
        assertEquals(400f, horizontal.position.y, 0.001f)
        assertEquals(listOf<KineticGuide>(KineticGuide.Horizontal(400f)), horizontal.guides)
    }

    @Test
    fun snapsToAnotherNodesRowAndColumn() {
        val other = Offset(250f, 150f)
        val result = KineticSnap.snap(Offset(255f, 700f), hub, listOf(other), threshold)
        assertEquals(250f, result.position.x, 0.001f)
        val row = KineticSnap.snap(Offset(80f, 143f), hub, listOf(other), threshold)
        assertEquals(150f, row.position.y, 0.001f)
    }

    @Test
    fun theNearestTargetWins() {
        val result = KineticSnap.snap(Offset(498f, 50f), hub, listOf(Offset(497f, 700f)), threshold)
        assertEquals(497f, result.position.x, 0.001f)
    }

    @Test
    fun snapsToTheMirrorPositionAcrossTheHub() {
        val other = Offset(700f, 600f)
        val result = KineticSnap.snap(Offset(306f, 193f), hub, listOf(other), threshold)
        assertEquals(300f, result.position.x, 0.001f)
        assertEquals(200f, result.position.y, 0.001f)
        assertEquals(2, result.guides.size)
    }

    @Test
    fun snapsToTheRingOfAnotherNodeWhenNoAxisMatches() {
        val other = Offset(620f, 560f)
        val raw = Offset(350f, 540f)
        val result = KineticSnap.snap(raw, hub, listOf(other), threshold)
        val ring = hypot(other.x - hub.x, other.y - hub.y)
        assertEquals(ring, hypot(result.position.x - hub.x, result.position.y - hub.y), 0.5f)
        assertEquals(listOf<KineticGuide>(KineticGuide.Ring(ring)), result.guides)
    }

    @Test
    fun anAxisSnapKeepsTheOtherAxisFree() {
        val result = KineticSnap.snap(Offset(503f, 277f), hub, emptyList(), threshold)
        assertEquals(277f, result.position.y, 0.001f)
    }

    @Test
    fun zeroThresholdNeverSnaps() {
        val raw = Offset(500f, 400f)
        val result = KineticSnap.snap(Offset(501f, 399f), hub, listOf(raw), 0f)
        assertEquals(Offset(501f, 399f), result.position)
        assertTrue(result.guides.isEmpty())
    }
}
