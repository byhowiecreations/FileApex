package com.fileapex.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The refresh icon may only be on screen while a finger pulls it or a refresh runs. */
class PullToRefreshTest {
    private var refreshing by mutableStateOf(false)
    private var refreshes = 0
    private var onPulled: () -> Unit = {}
    private lateinit var pull: PullToRefreshState
    private var time = 0L

    private val scene = ImageComposeScene(width = 400, height = 800, density = Density(1f)) {
        pull = rememberPullToRefreshState()
        PullToRefresh(refreshing, onRefresh = { refreshes++; onPulled() }, Modifier.fillMaxSize(), pull) {
            LazyColumn(Modifier.fillMaxSize()) { items(60) { Box(Modifier.fillMaxWidth().height(60.dp)) } }
        }
    }

    @After
    fun close() = scene.close()

    private fun frames(count: Int) = repeat(count) {
        time += 16
        scene.render(time * 1_000_000L).close()
    }

    private fun touch(type: PointerEventType, y: Float) {
        scene.sendPointerEvent(type, Offset(200f, y), timeMillis = time, type = PointerType.Touch)
        frames(1)
    }

    private fun pullDown(from: Float = 200f, by: Float = 400f) {
        frames(2)
        touch(PointerEventType.Press, from)
        repeat(10) { touch(PointerEventType.Move, from + by * (it + 1) / 10) }
        assertTrue("the pull shows the icon", pull.distanceFraction > 0f)
        touch(PointerEventType.Release, from + by)
    }

    private fun tap() {
        touch(PointerEventType.Press, 500f)
        touch(PointerEventType.Release, 500f)
    }

    @Test
    fun aTouchWhileTheIconIsLeavingDoesNotFreezeIt() {
        pullDown()
        assertEquals(1, refreshes)
        tap()
        frames(120)
        assertEquals(0f, pull.distanceFraction, 0.001f)
    }

    @Test
    fun aShortPullThatIsTouchedAgainLeavesNoIconEither() {
        pullDown(by = 90f)
        assertEquals(0, refreshes)
        tap()
        frames(120)
        assertEquals(0f, pull.distanceFraction, 0.001f)
    }

    @Test
    fun theIconStaysForAsLongAsTheRefreshRuns() {
        onPulled = { refreshing = true }
        pullDown()
        frames(120)
        assertEquals(1f, pull.distanceFraction, 0.01f)
        refreshing = false
        frames(120)
        assertEquals(0f, pull.distanceFraction, 0.001f)
    }

    @Test
    fun aHeldPullIsNotTakenAway() {
        frames(2)
        touch(PointerEventType.Press, 200f)
        repeat(10) { touch(PointerEventType.Move, 200f + 40f * (it + 1)) }
        val held = pull.distanceFraction
        frames(60)
        assertEquals(held, pull.distanceFraction, 0.001f)
        touch(PointerEventType.Release, 600f)
    }

    /** A mouse wheel or trackpad, as iPhone Mirroring sends it, never lets go, so nothing would take the icon away again. */
    @Test
    fun wheelingBackToTheTopLeavesNoIcon() {
        frames(2)
        wheel(times = 6, by = 3f)
        wheel(times = 12, by = -6f)
        frames(120)
        assertEquals(0f, pull.distanceFraction, 0.001f)
        assertEquals(0, refreshes)
    }

    private fun wheel(times: Int, by: Float) = repeat(times) {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 400f), scrollDelta = Offset(0f, by), timeMillis = time, type = PointerType.Mouse)
        frames(3)
    }
}
