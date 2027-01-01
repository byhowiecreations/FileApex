package com.fileapex.ui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.fileapex.di.FileApexServices

/** The same density with the font scale multiplied by [percent]; 100 returns [base] unchanged. */
internal fun scaledForText(base: Density, percent: Int): Density =
    if (percent == 100) base else Density(base.density, base.fontScale * percent / 100f)

/**
 * A bottom bar's tabs share the window width, so its labels grow only as far as a word still fits in a tab. The pages
 * above it keep the full scale.
 */
internal fun cappedForNavigation(base: Density, barWidthDp: Float): Density {
    val cap = (MAX_NAVIGATION_FONT_SCALE * barWidthDp / FULL_NAVIGATION_SCALE_WIDTH_DP).coerceIn(1f, MAX_NAVIGATION_FONT_SCALE)
    return if (base.fontScale <= cap) base else Density(base.density, cap)
}

private const val MAX_NAVIGATION_FONT_SCALE = 1.25f
private const val FULL_NAVIGATION_SCALE_WIDTH_DP = 360f

@Composable
internal fun ProvideNavigationTextScale(content: @Composable () -> Unit) {
    BoxWithConstraints {
        CompositionLocalProvider(LocalDensity provides cappedForNavigation(LocalDensity.current, maxWidth.value), content = content)
    }
}

/** Applies the user's text size setting to everything below. */
@Composable
fun ProvideTextScale(content: @Composable () -> Unit) {
    val percent by FileApexServices.settings.textScale.percent.collectAsState()
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides scaledForText(base, percent), content = content)
}
