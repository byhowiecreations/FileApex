package com.fileapex.ui.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable

/** A 0 to 1 sweep that restarts every [periodMillis]; a steady [reducedValue] when motion is reduced. */
@Composable
fun rememberLoopProgress(periodMillis: Int, reducedValue: Float, label: String): Float {
    if (LocalReducedMotion.current) return reducedValue
    val transition = rememberInfiniteTransition(label = label)
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Restart),
        label = label
    ).value
}
