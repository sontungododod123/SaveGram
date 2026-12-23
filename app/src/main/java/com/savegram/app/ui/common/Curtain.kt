package com.savegram.app.ui.common

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.savegram.app.R
import com.savegram.app.ui.theme.Brand
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How much of the way in is shown. */
enum class Way {
    /** The app was opened by its icon. */
    FULL,

    /** Somebody comes back, or was sent here for something and wants to see that. */
    SHORT,

    /** Nothing moves. */
    NONE,
}

/** When something begins, in milliseconds after the first picture. The whole way in takes [end]. */
internal class Beats(val fall: Float, val hit: Float, val word: Float, val fold: Float, val end: Float) {
    companion object {
        /** Longer than a second is too long for something that is opened many times a day. */
        val FULL = Beats(fall = 40f, hit = 210f, word = 240f, fold = 460f, end = 860f)
        val SHORT = Beats(fall = 0f, hit = 110f, word = Float.MAX_VALUE, fold = 70f, end = 380f)
    }
}

/**
 * The way into the app and out of it, made of its mark. Coming in, the arrow falls into the tray, and the colour folds up into the
 * block at the top of the home screen. Going out, the screen itself is put into the tray. The last picture of the way out is the
 * first one of the way in, and it is also what Android shows while the app starts (see Theme.SaveGram.Start).
 *
 * Everything follows from [time] alone, so it can be looked at picture by picture, and Android's setting that removes animations
 * removes the waiting as well.
 */
@Stable
class Curtain(way: Way) {
    private enum class Act { IN, OPEN, OUT, SHUT }

    private var act by mutableStateOf(if (way == Way.NONE) Act.OPEN else Act.IN)
    private var beats by mutableStateOf(if (way == Way.FULL) Beats.FULL else Beats.SHORT)
    private var time by mutableFloatStateOf(0f)

    /** How far the back gesture has got. [side] is 1 when it came from the left, -1 from the right. */
    private var pull by mutableFloatStateOf(0f)
    private var side = 1

    /** Whoever taps does not want to watch. */
    private val hurry = MutableStateFlow(false)
    private val turn = Mutex()

    /** The person wants to see this. */
    var wanted by mutableStateOf(true)

    /** The colour of the app. Android's picture at the start knows nothing about it, so the first way in has to change to it. */
    var own by mutableStateOf(Brand.icon)

    /** The block of the home screen: where it ends, its colours, whether the arrow lies in the tray, and where the name of the app stands. */
    var bottom by mutableFloatStateOf(0f)
    var field by mutableStateOf(Brand.icon)
    var caught by mutableStateOf(false)
    var name by mutableStateOf<Offset?>(null)
    internal var frame: LayoutCoordinates? = null

    /** Where something stands on the screen, also while that is being put away. */
    fun place(what: LayoutCoordinates): Offset = frame?.takeIf { it.isAttached }?.localPositionOf(what, Offset.Zero) ?: what.positionInRoot()

    /** Said below the tray on the way out. */
    var words by mutableStateOf("")

    /** The app is there and nothing is in front of it. */
    val open get() = act == Act.OPEN
    val leaving get() = act == Act.OUT || act == Act.SHUT
    internal val drawn get() = act != Act.OPEN
    internal val pulled get() = act == Act.OUT || pull != 0f

    /** The app is hidden, so touches are not meant for it and Android's bars lie on the colour of the curtain. */
    val covering by derivedStateOf { act == Act.SHUT || act == Act.OUT || act == Act.IN && time < beats.fold + 60 }

    /** Something has fallen into the tray. */
    internal val landed get() = act == Act.IN && beats === Beats.FULL && time >= beats.hit || act == Act.OUT && time >= LANDED

    /** Until something of the app can be seen. */
    suspend fun opened() {
        snapshotFlow { act == Act.OPEN || act == Act.IN && time >= beats.fold }.first { it }
    }

    suspend fun enter() = turn.withLock {
        if (act == Act.SHUT) {
            beats = Beats.SHORT
            time = 0f
            act = Act.IN
        }
        if (act != Act.IN) return
        // The first ones take long, as the screen is put together then. The picture stands still that long.
        repeat(2) { withFrameNanos { } }
        run(beats.fold)
        run(beats.end)
        words = ""
        act = Act.OPEN
    }

    fun pull(progress: Float, fromLeft: Boolean) {
        side = if (fromLeft) 1 else -1
        pull = progress
    }

    suspend fun release() = animate(pull, 0f, animationSpec = Motion.snappy) { value, _ -> pull = value.coerceAtLeast(0f) }

    /** Returns once nothing but the colour is left. What is said below the tray stays while Android closes the window. */
    suspend fun leave() {
        time = 0f
        act = Act.OUT
        run(OUT)
        time = 0f
        pull = 0f
        act = Act.SHUT
    }

    fun hurry() {
        hurry.value = true
    }

    /** Moves on to the moment [end], or straight there once somebody is in a hurry. */
    private suspend fun run(end: Float) {
        if (time >= end) return
        hurry.value = false
        coroutineScope {
            val show = launch { animate(time, end, animationSpec = tween((end - time).toInt(), easing = LinearEasing)) { value, _ -> time = value } }
            val tap = launch {
                hurry.first { it }
                show.cancel()
            }
            show.join()
            tap.cancel()
        }
        time = end
    }

    internal val alpha get() = if (act == Act.IN) 1f - part(time, beats.end - 160, beats.end) else 1f

    /** In front of the app: all of it on the way in, the tray and what is below on the way out. */
    internal fun DrawScope.front(brush: Brush) {
        if (act == Act.OUT) {
            if (time < DROP) return
            val slot = stand().run { top + (Mark.TRAY - Mark.TOP) * scale }
            // The screen goes in behind the tray and does not come out below.
            clipRect(top = slot) { drawRect(own.base) }
            tray(brush)
        } else {
            way(brush)
        }
    }

    /** Behind the app: seen around the screen while that gets smaller. */
    internal fun DrawScope.behind(brush: Brush) {
        if (!pulled) return
        drawRect(own.base)
        if (act == Act.OUT && time < DROP) tray(brush)
        val card = card(size) ?: return
        // Printed out of register, like everything here.
        val shift = 5.dp.toPx() * (pull * 3).coerceAtLeast(part(time, 0f, 80f)).coerceAtMost(1f)
        listOf(own.first to -shift, own.second to shift).forEach { (color, by) ->
            withTransform({
                translate(card.x + by, card.y + by * 0.4f)
                rotate(card.tilt)
                scale(card.scale, card.scale)
            }) { drawRoundRect(color, cornerRadius = CornerRadius(card.corner)) }
        }
    }

    private fun DrawScope.way(brush: Brush) {
        val now = if (act == Act.SHUT) 0f else time
        val after = now - beats.hit
        val fold = Fold.transform(part(now, beats.fold, beats.end - 60))
        val low = lerp(size.height, bottom, fold)
        val corner = CornerRadius(28.dp.toPx() * fold)
        brush.block.reset()
        brush.block.addRoundRect(RoundRect(0f, 0f, size.width, low, bottomLeftCornerRadius = corner, bottomRightCornerRadius = corner))
        val middle = stand()
        clipPath(brush.block) {
            val base = lerp(own.base, field.base, fold)
            drawRect(if (beats === Beats.FULL && after < 2 * BAND_STEP + BAND_MS) Brand.icon.base else base)
            // Two colours run through the window, and the block's own right behind them.
            val from = Offset(size.width / 2, middle.top + (Mark.TRAY - Mark.TOP) * middle.scale)
            val reach = hypot(size.width / 2, maxOf(from.y, size.height - from.y))
            listOf(own.first, own.second, base).forEachIndexed { index, color ->
                val radius = reach * Band.transform(part(after, index * BAND_STEP, index * BAND_STEP + BAND_MS))
                if (radius > 0f) drawCircle(color, radius, from)
            }
            // Outside the home screen there is no place for the mark to go to.
            val at = if (bottom < 1f) middle else middle.to(standIn(Size(size.width, bottom)), fold)
            val lift = when {
                now < beats.hit -> Mark.LIFT * (1f - part(now, beats.fall, beats.hit).let { it * it })
                caught -> 0f
                else -> Mark.LIFT * fold
            }
            print(field.takeIf { fold > 0.5f } ?: own, brush.mark, at, lift, lerp(Color.White, base, fold), spread(after), squash(after))
        }
        word(brush, now, fold, middle)
        if (words.isNotEmpty()) farewell(brush, 1f - part(now, 0f, 120f), 0f)
    }

    /** The name comes up letter by letter, and then goes where it stands on the home screen. */
    private fun DrawScope.word(brush: Brush, now: Float, fold: Float, middle: Stand) {
        if (now < beats.word) return
        val text = brush.name
        val from = Offset((size.width - text.size.width) / 2, below(middle))
        val to = name ?: from
        val small = if (name == null) 1f else brush.shrink
        withTransform({
            val at = lerp(from, to, fold)
            translate(at.x, at.y)
            scale(lerp(1f, small, fold), lerp(1f, small, fold), Offset.Zero)
        }) {
            repeat(text.layoutInput.text.length) { index ->
                val box = text.getBoundingBox(index)
                val up = Rise.transform(part(now, beats.word + index * LETTER_STEP, beats.word + index * LETTER_STEP + LETTER_MS))
                if (up > 0f) clipRect(box.left, box.top, box.right, box.bottom) { drawText(text, topLeft = Offset(0f, box.height * (1f - up))) }
            }
        }
    }

    private fun DrawScope.tray(brush: Brush) {
        val after = time - LANDED
        val arrow = Rise.transform(part(time, ARROW, ARROW + 110))
        print(own, brush.mark, stand(), Mark.LIFT + 14f * (1f - arrow), Color.White, 1.4f * bump(after, 130f), squash(after), arrow)
        farewell(brush, part(time, 60f, 180f), 10.dp.toPx() * (1f - Rise.transform(part(time, 60f, 240f))))
    }

    private fun DrawScope.farewell(brush: Brush, alpha: Float, down: Float) {
        val text = brush.words(words)
        drawText(text, Color.White, Offset((size.width - text.size.width) / 2, below(stand()) + down), alpha)
    }

    private fun DrawScope.below(stand: Stand) = stand.top + Mark.HEIGHT * stand.scale + 28.dp.toPx()

    /** The mark in the middle of the window, as large as Android draws it there: 288 dp for an icon of 108 units. */
    private fun DrawScope.stand(): Stand = stand(size, this)
    private fun stand(size: Size, density: Density): Stand {
        val unit = with(density) { 288.dp.toPx() } / 108
        return Stand(size.width / 2 + (Mark.LEFT - 54) * unit, size.height / 2 + (Mark.TOP - 54) * unit, unit)
    }

    /** Where the screen is on its way into the tray: moved by [x] and [y], and how far its corners are rounded before it is made smaller. */
    internal class Card(val scale: Float, val x: Float, val y: Float, val tilt: Float, val corner: Float)

    /** Null while the screen fills the window. */
    internal fun Density.card(window: Size): Card? {
        if (!pulled || window.isEmpty()) return null
        val stand = stand(window, this)
        val slot = stand.top + (Mark.TRAY - Mark.TOP) * stand.scale - window.height / 2
        val small = 31f * stand.scale / window.width
        val half = window.height * small / 2
        val now = if (act == Act.OUT) time else 0f
        val gathered = Fold.transform(part(now, 0f, GATHER_MS))
        val fallen = part(now, DROP, DROP + DROP_MS).let { it * it }
        val scale = lerp(1f - 0.1f * pull, small, gathered)
        val round = lerp(28.dp.toPx() * maxOf(pull, part(now, 0f, 80f)), 9.dp.toPx(), gathered)
        return Card(
            scale, side * 10.dp.toPx() * pull * (1f - gathered), lerp(lerp(0f, slot - half - 14.dp.toPx(), gathered), slot + half + 6.dp.toPx(), fallen),
            -7f * side * sin(PI.toFloat() * gathered), round / scale,
        )
    }

    private fun Stand.to(other: Stand, part: Float) = Stand(lerp(left, other.left, part), lerp(top, other.top, part), lerp(scale, other.scale, part))

    /** Pressed down by what fell into the tray, and swinging back. */
    private fun squash(after: Float) = 0.42f * bump(after, 70f)
    private fun bump(after: Float, fades: Float) = if (after <= 0f) 0f else exp(-after / fades) * sin(after / 42f)

    /** The other two colours jump out from under the mark, a little too far. */
    private fun spread(after: Float) = if (after <= 0f) 0f else 1f - exp(-after / 110f) * cos(after / 42f)

    /** What is needed for drawing and must not be made again for every picture. */
    internal class Brush(val name: TextLayoutResult, val shrink: Float, private val measure: (String) -> TextLayoutResult) {
        val mark = Mark()
        val block = Path()
        private var last: Pair<String, TextLayoutResult>? = null
        fun words(text: String): TextLayoutResult = last?.takeIf { it.first == text }?.second ?: measure(text).also { last = text to it }
    }

    internal companion object {
        /** How far [now] has got on its way from [start] to [end], 0 to 1. */
        fun part(now: Float, start: Float, end: Float) = ((now - start) / (end - start)).coerceIn(0f, 1f)

        private val Fold = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
        private val Band = CubicBezierEasing(0.2f, 0.3f, 0.3f, 1f)
        private val Rise = CubicBezierEasing(0.1f, 0.8f, 0.2f, 1f)
        private const val BAND_MS = 380f
        private const val BAND_STEP = 55f
        private const val LETTER_MS = 150f
        private const val LETTER_STEP = 14f

        /** The way out: the screen gathers above the tray, drops into it, and the arrow takes its place. */
        private const val GATHER_MS = 220f
        const val DROP = 190f
        private const val DROP_MS = 130f
        private const val LANDED = 290f
        private const val ARROW = 300f
        const val OUT = 440f
    }
}

val LocalCurtain = staticCompositionLocalOf { Curtain(Way.NONE) }

/** For the screen that is put into the tray. */
fun Modifier.putAway(curtain: Curtain): Modifier = graphicsLayer {
    val card = with(curtain) { card(size) } ?: return@graphicsLayer
    scaleX = card.scale
    scaleY = card.scale
    translationX = card.x
    translationY = card.y
    rotationZ = card.tilt
    shape = RoundedCornerShape(card.corner)
    clip = true
}.onPlaced { curtain.frame = it }

@Composable
private fun rememberBrush(): Curtain.Brush {
    val measurer = rememberTextMeasurer()
    val large = MaterialTheme.typography.displaySmall
    val small = MaterialTheme.typography.titleLarge
    val said = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center)
    val name = stringResource(R.string.app_name)
    return remember(measurer, large, name) {
        fun measure(text: String, style: TextStyle, width: Int) = measurer.measure(text, style.copy(color = Color.White), constraints = Constraints(maxWidth = width))
        Curtain.Brush(measure(name, large, Constraints.Infinity), small.fontSize.value / large.fontSize.value) { measure(it, said, 900) }
    }
}

/** Lies behind the app. */
@Composable
fun CurtainBehind(curtain: Curtain) {
    val brush = rememberBrush()
    Canvas(Modifier.fillMaxSize()) { with(curtain) { behind(brush) } }
}

/** Lies in front of the app, and takes the touches as long as it hides what they would hit. */
@Composable
fun CurtainInFront(curtain: Curtain) {
    if (!curtain.drawn) return
    val brush = rememberBrush()
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    LaunchedEffect(curtain) {
        snapshotFlow { curtain.landed }.first { it }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    Canvas(
        Modifier.fillMaxSize().graphicsLayer { alpha = curtain.alpha }
            .then(if (curtain.covering) Modifier.pointerInput(curtain) { detectTapGestures(onPress = { curtain.hurry() }) } else Modifier),
    ) { with(curtain) { front(brush) } }
}
