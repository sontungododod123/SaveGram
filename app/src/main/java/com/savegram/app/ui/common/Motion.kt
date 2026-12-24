package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** All timings and spring physics of the app, except for the way into it and out of it, see [Curtain]. */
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

    /** A thumbnail growing into the viewer and back; what surrounds it only fades. */
    val mediaBounds: FiniteAnimationSpec<Rect> =
        spring(dampingRatio = 0.86f, stiffness = 420f, visibilityThreshold = Rect.VisibilityThreshold)
    val mediaIn: EnterTransition = fadeIn(tween(220))
    val mediaOut: ExitTransition = fadeOut(tween(APPEAR_MS))

    /** The picture that leaves waits until the other one covers it: if both were half gone, the list would shine through. */
    val pictureIn: EnterTransition = fadeIn(tween(LEAVE_MS))
    val pictureOut: ExitTransition = fadeOut(tween(LEAVE_MS, delayMillis = LEAVE_MS))
    val barIn: EnterTransition = slideInVertically(arrive()) { it } + fadeIn(tween(APPEAR_MS))
    val barOut: ExitTransition = slideOutVertically(tween(APPEAR_MS)) { it } + fadeOut(tween(LEAVE_MS))
    /** A card from the lower edge. */
    val sheetIn: EnterTransition = slideInVertically(tween(320, easing = Decelerate)) { it }
    val sheetOut: ExitTransition = slideOutVertically(tween(200)) { it }
    val railIn: EnterTransition = slideInHorizontally(arrive()) { -it } + fadeIn(tween(APPEAR_MS))
    val railOut: ExitTransition = slideOutHorizontally(tween(APPEAR_MS)) { -it } + fadeOut(tween(LEAVE_MS))

    val revealIn: EnterTransition = expandVertically(tween(220, easing = Decelerate)) + fadeIn(tween(180))
    val revealOut: ExitTransition = shrinkVertically(tween(180)) + fadeOut(tween(120))
    val fabIn: EnterTransition = scaleIn(snappy, initialScale = 0.8f) + fadeIn(tween(160))
    val fabOut: ExitTransition = scaleOut(tween(140), targetScale = 0.8f) + fadeOut(tween(120))

    /** One content replacing another in the same place. */
    val swapIn: EnterTransition = fadeIn(tween(APPEAR_MS))
    val swapOut: ExitTransition = fadeOut(tween(LEAVE_MS))
    val iconIn: EnterTransition = scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.6f) + fadeIn(tween(LEAVE_MS))
    val iconOut: ExitTransition = scaleOut(tween(LEAVE_MS), targetScale = 0.6f) + fadeOut(tween(LEAVE_MS))
    val light: FiniteAnimationSpec<Color> = spring(stiffness = Spring.StiffnessMediumLow)
    val progress: FiniteAnimationSpec<Float> = tween(250, easing = LinearEasing)

    val shimmer: InfiniteRepeatableSpec<Float> = infiniteRepeatable(tween(1_100, easing = LinearEasing))

    /** A block taking on the colour of what was recognised, and the arrow of the mark landing in its tray. */
    val flood: FiniteAnimationSpec<Float> = tween(520, easing = CubicBezierEasing(0.3f, 0f, 0.15f, 1f))
    val drop: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)

    /** Sideways, in dp: something went wrong here. */
    val shake: FiniteAnimationSpec<Float> = keyframes {
        durationMillis = 300
        6f at 50
        -6f at 110
        4f at 170
        -2f at 230
    }

    /** The light in the dock: one end sets off, the other catches up. */
    val lead: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 900f)
    val follow: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 340f)
    val still: FiniteAnimationSpec<Float> = snap()

    /** A saved picture on its way into the library. */
    val flight: FiniteAnimationSpec<Float> = tween(520, easing = CubicBezierEasing(0.4f, 0.1f, 0.6f, 1f))

    /** A bar growing under the finger. */
    val grow: FiniteAnimationSpec<Dp> = spring(dampingRatio = 0.6f, stiffness = 800f)

    /** Colours going round a picture twice, ever slower. */
    val orbit: FiniteAnimationSpec<Float> = tween(2_600, easing = Decelerate)

    /** A bell, in degrees, hanging from its top. */
    val swing: FiniteAnimationSpec<Float> = keyframes {
        durationMillis = 900
        16f at 110
        -14f at 270
        10f at 430
        -7f at 580
        4f at 730
    }

    /** What was asked for sinks into its tray. */
    val burst: FiniteAnimationSpec<Float> = tween(620, easing = LinearEasing)

    /** A card thrown out of the window. */
    val throwOut: FiniteAnimationSpec<Offset> = tween(220, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.6f))

    /** For something that arrives and comes to rest. */
    val settle: Easing = Decelerate

    /** One step of a clock that runs out. */
    val tick: FiniteAnimationSpec<Float> = tween(90, easing = LinearEasing)

    private const val ENTRANCE_STEP_MS = 35
    private const val ENTRANCE_ROWS = 8
    private const val ENTRANCE_ROW_MS = 220
    const val ENTRANCE_MS = (ENTRANCE_ROWS - 1) * ENTRANCE_STEP_MS + ENTRANCE_ROW_MS
    val entranceRise = 16.dp

    /** How far row [index] has arrived, 0 to 1, [time] milliseconds after the first one set off. Rows past the limit come with the last. */
    fun entrance(time: Float, index: Int): Float =
        Decelerate.transform(((time - index.coerceIn(0, ENTRANCE_ROWS - 1) * ENTRANCE_STEP_MS) / ENTRANCE_ROW_MS).coerceIn(0f, 1f))

    /** For list rows: appearing, moving up or down, disappearing. */
    val rowIn: FiniteAnimationSpec<Float> = tween(APPEAR_MS)
    val rowMove: FiniteAnimationSpec<IntOffset> = spring(stiffness = 1_200f, visibilityThreshold = IntOffset.VisibilityThreshold)
    val rowOut: FiniteAnimationSpec<Float> = tween(LEAVE_MS)
}

/**
 * The rows a screen opens with arrive one after the other. A single clock runs for all of them, so rows that come into view
 * later find it finished, and the system setting that removes animations also removes the waiting.
 */
class Entrance(private val scope: CoroutineScope, begun: Boolean) {
    var begun = begun
        private set
    private val clock = Animatable(if (begun) Motion.ENTRANCE_MS.toFloat() else 0f)

    fun begin() {
        if (begun) return
        begun = true
        val end = Motion.ENTRANCE_MS.toFloat()
        scope.launch { clock.animateTo(end, tween(Motion.ENTRANCE_MS, easing = LinearEasing)) }
    }

    fun progress(index: Int) = Motion.entrance(clock.value, index)
}

/** Kept with the screen, so that coming back to it does not play the entrance again. */
@Composable
fun rememberEntrance(): Entrance {
    val scope = rememberCoroutineScope()
    return rememberSaveable(saver = Saver({ it.begun }, { Entrance(scope, it) })) { Entrance(scope, begun = false) }
}

/** Row number [index] of the list that [entrance] belongs to. It starts with the first row, however long loading took. */
@Composable
fun Modifier.arriving(entrance: Entrance, index: Int): Modifier {
    val curtain = LocalCurtain.current
    LaunchedEffect(entrance) {
        curtain.opened() // nobody would see it before
        entrance.begin()
    }
    return graphicsLayer {
        val progress = entrance.progress(index)
        alpha = progress
        translationY = Motion.entranceRise.toPx() * (1f - progress)
    }
}

/** What a thumbnail needs to grow into the viewer. The same file may lie on several screens, so [origin] names the one it was opened from. */
class SharedMedia(val transition: SharedTransitionScope, val screen: AnimatedVisibilityScope, val origin: String)

val LocalSharedMedia = staticCompositionLocalOf<SharedMedia?> { null }

fun sharedMediaKey(origin: String, uri: String) = "media:$origin:$uri"

val ThumbCorner = 6.dp

/** Connects a thumbnail with the viewer ([fullScreen]) that opens the same [uri]. The corners straighten on the way. */
@Composable
fun Modifier.sharedMedia(uri: String?, corner: Dp = ThumbCorner, fullScreen: Boolean = false): Modifier {
    val shared = LocalSharedMedia.current
    if (shared == null || uri == null) return this
    val radius = shared.screen.transition.animateDp(label = "mediaCorner") { state ->
        if ((state == EnterExitState.Visible) == fullScreen) 0.dp else corner
    }
    val clip = remember(radius) {
        object : SharedTransitionScope.OverlayClip {
            override fun getClipPath(
                sharedContentState: SharedTransitionScope.SharedContentState, bounds: Rect, layoutDirection: LayoutDirection, density: Density,
            ) = Path().apply { addRoundRect(RoundRect(bounds, CornerRadius(with(density) { radius.value.toPx().coerceAtLeast(0f) }))) }
        }
    }
    return with(shared.transition) {
        sharedBounds(
            rememberSharedContentState(sharedMediaKey(shared.origin, uri)), shared.screen,
            enter = Motion.pictureIn, exit = Motion.pictureOut, boundsTransform = { _, _ -> Motion.mediaBounds },
            clipInOverlayDuringTransition = clip,
        )
    }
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
