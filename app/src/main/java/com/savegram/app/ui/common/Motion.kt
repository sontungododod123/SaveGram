package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/** All timings and spring physics of the app. */
object Motion {
    private const val ARRIVE_MS = 260
    private const val APPEAR_MS = 160
    private const val LEAVE_MS = 110
    private val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private fun <T> arrive(): FiniteAnimationSpec<T> = tween(ARRIVE_MS, easing = Decelerate)

    /** [direction] is 1 when the new screen comes from the right, -1 from the left. */
    fun enter(direction: Int): EnterTransition = slideInHorizontally(arrive()) { direction * it / 5 } + fadeIn(tween(APPEAR_MS))
    fun exit(direction: Int): ExitTransition = slideOutHorizontally(arrive()) { -direction * it / 10 } + fadeOut(tween(LEAVE_MS))

    val touch: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow)
    val snappy: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)
    val gentle: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
    val sizeGentle: FiniteAnimationSpec<IntSize> =
        spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow, visibilityThreshold = IntSize.VisibilityThreshold)
    val offsetSnappy: FiniteAnimationSpec<Offset> =
        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium, visibilityThreshold = Offset.VisibilityThreshold)

    val zoomIn: EnterTransition = scaleIn(arrive(), initialScale = 0.92f) + fadeIn(tween(APPEAR_MS))
    val zoomOut: ExitTransition = scaleOut(tween(APPEAR_MS), targetScale = 0.92f) + fadeOut(tween(APPEAR_MS))
    val still: EnterTransition = fadeIn(tween(LEAVE_MS))
    val barIn: EnterTransition = slideInVertically(arrive()) { it } + fadeIn(tween(APPEAR_MS))
    val barOut: ExitTransition = slideOutVertically(tween(APPEAR_MS)) { it } + fadeOut(tween(LEAVE_MS))

    val revealIn: EnterTransition = expandVertically(tween(220, easing = Decelerate)) + fadeIn(tween(180))
    val revealOut: ExitTransition = shrinkVertically(tween(180)) + fadeOut(tween(120))
    val fabIn: EnterTransition = scaleIn(snappy, initialScale = 0.8f) + fadeIn(tween(160))
    val fabOut: ExitTransition = scaleOut(tween(140), targetScale = 0.8f) + fadeOut(tween(120))

    /** For list rows: appearing, moving up or down, disappearing. */
    val rowIn: FiniteAnimationSpec<Float> = tween(APPEAR_MS)
    val rowMove: FiniteAnimationSpec<IntOffset> = spring(stiffness = 1_200f, visibilityThreshold = IntOffset.VisibilityThreshold)
    val rowOut: FiniteAnimationSpec<Float> = tween(LEAVE_MS)
}

/** Clickable that compresses gently under the finger. */
@Composable
fun Modifier.pressable(haptic: Boolean = false, onClick: () -> Unit): Modifier {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.96f else 1f, Motion.touch, label = "press")
    val haptics = LocalHapticFeedback.current
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(touches, LocalIndication.current) {
            if (haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/** Smoothly animates integer transitions (counters, badges, progress totals). */
@Composable
fun AnimatedCount(
    count: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    format: (Int) -> String = { it.toString() },
) {
    AnimatedContent(
        targetState = count,
        modifier = modifier,
        transitionSpec = {
            val dir = if (targetState >= initialState) 1 else -1
            (slideInVertically(tween(180)) { dir * it / 2 } + fadeIn(tween(150))) togetherWith
                (slideOutVertically(tween(140)) { -dir * it / 2 } + fadeOut(tween(120)))
        },
        label = "count",
    ) { value ->
        Text(format(value), style = style, color = color)
    }
}
