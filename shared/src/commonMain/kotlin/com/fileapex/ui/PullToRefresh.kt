package com.fileapex.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Pull to refresh for a finger only. A wheel or trackpad (a mouse on a tablet, iPhone Mirroring) that scrolls back to the
 * top counts as a pull too, but it never lets go, so the icon stayed on screen.
 */
@Composable
fun PullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = rememberPullToRefreshState(),
    content: @Composable BoxScope.() -> Unit
) {
    val fingerOnly = remember { FingerOnlyPull() }
    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = modifier, state = state) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(fingerOnly) {
                    awaitPointerEventScope {
                        while (true) fingerOnly.pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    }
                }
                .nestedScroll(fingerOnly),
            content = content
        )
    }
}

private class FingerOnlyPull : NestedScrollConnection {
    var pressed = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (pressed || available.y <= 0f) Offset.Zero else Offset(0f, available.y)
}
