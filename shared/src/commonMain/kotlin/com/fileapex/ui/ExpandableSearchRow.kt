package com.fileapex.ui

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.composed
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import com.fileapex.ui.motion.MotionKind
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.fileapex.i18n.stringRes
import com.fileapex.ui.theme.LocalJadedHazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

internal val ExpandableSearchRowHeight = 44.dp
internal val ChipSearchRowHeight = 36.dp
private val MinOpenSearchWidth = 220.dp
private val PlacesChipRoom = 100.dp

/** Lets the screen around a search pill close it, with the pill's place on screen so a press inside it is not "outside". */
internal class SearchHost {
    var open by mutableStateOf(false)
    var bounds: Rect? = null
    /** The share of the explorer's width held by the right pane while two panes show, null otherwise; the divider moves it. */
    var rightPaneFraction by mutableStateOf<Float?>(null)
    var closeIfEmpty: () -> Unit = {}
}

internal val LocalSearchHost = androidx.compose.runtime.staticCompositionLocalOf<SearchHost?> { null }

/** A press anywhere outside the open search pill closes it, when it holds no text. Nothing is consumed. */
internal fun Modifier.closeSearchOnOutsidePress(host: SearchHost): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { origin = it.positionInWindow() }.pointerInput(host) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val inside = host.bounds?.contains(origin + down.position) == true
            if (host.open && !inside) host.closeIfEmpty()
        }
    }
}

/**
 * Shared sliding search pill that starts as a circular magnifying-glass icon alongside [leading]
 * content and expands smoothly across the row when tapped, shrinking back when closed or blurred empty.
 */
@Composable
internal fun ExpandableSearchPillRow(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    leading: @Composable (modifier: Modifier, compact: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    collapseLeadingCompletely: Boolean = false,
    constrainHeight: Boolean = true,
    useJadedStyle: Boolean = false,
    useLightChrome: Boolean = false,
    searchPillModifier: Modifier = Modifier,
    /** Replaces [leading]: chips that stay beside the search, which opens to at most half the row. Told when the field is open. */
    chipsLeading: (@Composable () -> Unit)? = null,
    searchHost: SearchHost? = null,
    /** The file manager's filter bar keeps the small search button whether or not chips sit beside it. */
    compactHeight: Boolean = false
) {
    val rowHeight = if (chipsLeading != null || compactHeight) ChipSearchRowHeight else ExpandableSearchRowHeight
    var open by rememberKept("search-open") { mutableStateOf(false) }
    var wasFocused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val showField = open || query.isNotEmpty()
    val fraction by animateFloatAsState(
        targetValue = if (showField) 1f else 0f,
        animationSpec = if (showField) FileApexMotion.enter(MotionKind.Move, LocalReducedMotion.current) else FileApexMotion.exit(MotionKind.Move, LocalReducedMotion.current)
    )
    val queryNow by rememberUpdatedState(query)
    if (searchHost != null) {
        SideEffect {
            searchHost.open = open || query.isNotEmpty()
            searchHost.closeIfEmpty = {
                if (queryNow.isEmpty()) {
                    wasFocused = false
                    open = false
                }
            }
        }
        DisposableEffect(searchHost) { onDispose { searchHost.open = false } }
    }
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            focus.requestFocus()
        } else {
            wasFocused = false
        }
    }

    val pill = RoundedCornerShape(50)
    val ink = when {
        useJadedStyle -> Color(0xFFE4EEEF)
        useLightChrome -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val hintColor = when {
        useJadedStyle -> Color(0xFFB7C4C6)
        useLightChrome -> Color.White.copy(alpha = 0.75f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconColor = when {
        useJadedStyle -> Color(0xFFB7C4C6)
        useLightChrome -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }

    BoxWithConstraints(modifier = if (constrainHeight) modifier.height(rowHeight) else modifier) {
        val baseGap = 8.dp
        val collapsedWidth = rowHeight.coerceAtMost(maxWidth)
        val expandedWidth = if (collapseLeadingCompletely) {
            maxWidth
        } else if (chipsLeading != null) {
            val wanted = searchHost?.rightPaneFraction?.let { maxWidth * it } ?: (maxWidth / 2)
            val room = (maxWidth - collapsedWidth - baseGap - PlacesChipRoom).coerceAtLeast(collapsedWidth)
            wanted.coerceAtLeast(MinOpenSearchWidth).coerceAtMost(room)
        } else {
            (maxWidth - collapsedWidth - baseGap).coerceAtLeast(collapsedWidth)
        }
        val searchWidth = lerp(collapsedWidth, expandedWidth, fraction)
        val gap = if (collapseLeadingCompletely) baseGap * (1f - fraction) else baseGap
        val leadingWidth = (maxWidth - gap - searchWidth).coerceAtLeast(0.dp)

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leadingWidth > 1.dp) {
                Box(
                    modifier = Modifier
                        .width(leadingWidth)
                        .then(if (constrainHeight) Modifier.height(rowHeight) else Modifier)
                        .then(
                            if (!collapseLeadingCompletely && chipsLeading == null) {
                                Modifier.clip(pill).clickable(enabled = showField) {
                                    onQueryChange("")
                                    wasFocused = false
                                    open = false
                                }
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (chipsLeading != null) chipsLeading() else leading(if (constrainHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), leadingWidth < 170.dp)
                }
            }
            if (gap > 0.dp) {
                Spacer(modifier = Modifier.width(gap))
            }

            val pillVisualModifier = searchPillLook(showField, useJadedStyle, useLightChrome, pill)

            Row(
                modifier = searchPillModifier
                    .width(searchWidth)
                    .height(rowHeight)
                    .onGloballyPositioned { searchHost?.bounds = it.boundsInWindow() }
                    .clip(pill)
                    .then(pillVisualModifier)
                    .clickable(enabled = !showField) { open = true }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = placeholder,
                    tint = iconColor,
                    modifier = Modifier.size(22.dp)
                )
                if (showField) {
                    Spacer(modifier = Modifier.width(8.dp))
                    val searchField = rememberKeptField("search", query, onQueryChange)
                    BasicTextField(
                        value = searchField.value,
                        onValueChange = searchField::change,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink),
                        cursorBrush = SolidColor(if (useJadedStyle || useLightChrome) ink else MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focus)
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    wasFocused = true
                                } else if (wasFocused && query.isEmpty()) {
                                    wasFocused = false
                                    open = false
                                }
                            }
                            .keepFocusAcrossLayouts("search")
                            .onPreviewKeyEvent { event ->
                                if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) {
                                    onQueryChange("")
                                    wasFocused = false
                                    open = false
                                    true
                                } else {
                                    false
                                }
                            },
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = placeholder,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = hintColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    if ((query.isNotEmpty() || collapseLeadingCompletely || chipsLeading != null) && fraction > 0.2f) {
                        IconButton(
                            onClick = {
                                if (query.isNotEmpty()) {
                                    onQueryChange("")
                                } else {
                                    wasFocused = false
                                    open = false
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringRes("clear"),
                                tint = hintColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The border and fill of the search pill for the plain, light-chrome and Jaded looks. */
@Composable
private fun searchPillLook(showField: Boolean, useJadedStyle: Boolean, useLightChrome: Boolean, pill: Shape): Modifier {
    val haze = if (useJadedStyle) LocalJadedHazeState.current else null
    return when {
        useJadedStyle -> {
            Modifier
                .then(
                    if (haze != null) {
                        Modifier.hazeEffect(
                            state = haze,
                            style = HazeStyle(
                                backgroundColor = Color.Transparent,
                                tints = listOf(HazeTint(Color.White.copy(alpha = 0.09f))),
                                blurRadius = 24.dp,
                                noiseFactor = 0.04f
                            )
                        )
                    } else {
                        Modifier
                    }
                )
                .background(Color.White.copy(alpha = 0.09f))
                .border(
                    width = if (showField) 1.5.dp else 1.dp,
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (showField) 0.45f else 0.28f),
                        1f to Color.White.copy(alpha = if (showField) 0.18f else 0.10f)
                    ),
                    shape = pill
                )
        }
        useLightChrome -> {
            Modifier
                .background(Color.White.copy(alpha = if (showField) 0.14f else 0.08f))
                .border(
                    width = if (showField) 1.5.dp else 1.dp,
                    color = Color.White.copy(alpha = if (showField) 0.9f else 0.45f),
                    shape = pill
                )
        }
        else -> {
            Modifier.border(
                width = if (showField) 2.dp else 1.dp,
                color = if (showField) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = pill
            )
        }
    }
}
