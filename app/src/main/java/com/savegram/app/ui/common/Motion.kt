package com.savegram.app.ui.common

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset

/** All timings of the app. What leaves is gone almost at once; what arrives covers most of its way in the first frames. */
object Motion {
    private const val ARRIVE_MS = 240
    private const val APPEAR_MS = 140
    private const val LEAVE_MS = 90
    private val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private fun <T> arrive(): FiniteAnimationSpec<T> = tween(ARRIVE_MS, easing = Decelerate)

    /** [direction] is 1 when the new screen comes from the right, -1 from the left. */
    fun enter(direction: Int): EnterTransition = slideInHorizontally(arrive()) { direction * it / 6 } + fadeIn(tween(APPEAR_MS))
    fun exit(direction: Int): ExitTransition = slideOutHorizontally(arrive()) { -direction * it / 12 } + fadeOut(tween(LEAVE_MS))

    val zoomIn: EnterTransition = scaleIn(arrive(), initialScale = 0.9f) + fadeIn(tween(APPEAR_MS))
    val zoomOut: ExitTransition = scaleOut(tween(APPEAR_MS), targetScale = 0.9f) + fadeOut(tween(APPEAR_MS))
    val still: EnterTransition = fadeIn(tween(LEAVE_MS))
    val barIn: EnterTransition = slideInVertically(arrive()) { it } + fadeIn(tween(APPEAR_MS))
    val barOut: ExitTransition = slideOutVertically(tween(APPEAR_MS)) { it } + fadeOut(tween(APPEAR_MS))

    /** For list rows: appearing, moving up or down, disappearing. */
    val rowIn: FiniteAnimationSpec<Float> = tween(APPEAR_MS)
    val rowMove: FiniteAnimationSpec<IntOffset> = spring(stiffness = 1_200f, visibilityThreshold = IntOffset.VisibilityThreshold)
    val rowOut: FiniteAnimationSpec<Float> = tween(LEAVE_MS)

    /** Follows the finger: quick, with a hint of bounce. */
    val touch: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)
}

/** Clickable that gives way a little under the finger. */
@Composable
fun Modifier.pressable(onClick: () -> Unit): Modifier {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.95f else 1f, Motion.touch, label = "press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(touches, LocalIndication.current, onClick = onClick)
}
