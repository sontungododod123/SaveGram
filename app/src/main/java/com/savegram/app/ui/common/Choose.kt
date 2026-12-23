package com.savegram.app.ui.common

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntRect
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What choosing with one stroke has to know about a grid: which cell lies where, and how to move it. */
class GridView(val scroll: ScrollableState, val keyAt: (Offset) -> Any?)

private fun inside(at: Offset, offset: IntOffset, size: IntSize) = size.toIntRect().contains(at.round() - offset)

@Composable
fun rememberGridView(state: LazyGridState) =
    remember(state) { GridView(state) { at -> state.layoutInfo.visibleItemsInfo.find { inside(at, it.offset, it.size) }?.key } }

@Composable
fun rememberGridView(state: LazyStaggeredGridState) =
    remember(state) { GridView(state) { at -> state.layoutInfo.visibleItemsInfo.find { inside(at, it.offset, it.size) }?.key } }

/** Set while a long press is held: the cell below still sees the finger lift as a tap and must not undo the choice. */
@Stable
class Press {
    var long: Boolean = false
        internal set
}

/**
 * Holding a cell down starts choosing. Moving on from there takes in everything between the first cell and the one under the finger, and gives back what
 * the finger leaves again. At the edges the grid moves along. [keys] are the cells in their order, [chosen] those that are chosen now.
 */
@Composable
fun Modifier.strokeToChoose(grid: GridView, keys: List<Any>, chosen: Set<Any>, press: Press, onChoose: (Set<Any>) -> Unit): Modifier {
    val order by rememberUpdatedState(keys)
    val now by rememberUpdatedState(chosen)
    val choose by rememberUpdatedState(onChoose)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    return pointerInput(grid) {
        var first: Any? = null
        var before = emptySet<Any>()
        var last: Any? = null
        var finger = Offset.Zero
        var moving: Job? = null
        fun reach() {
            val start = order.indexOf(first)
            val key = grid.keyAt(finger)
            val end = order.indexOf(key)
            if (start < 0 || end < 0 || key == last) return
            last = key
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            choose(before + order.subList(minOf(start, end), maxOf(start, end) + 1))
        }
        fun stop() {
            moving?.cancel()
            first = null
            press.long = false
        }
        detectDragGesturesAfterLongPress(
            onDragStart = { at ->
                val key = grid.keyAt(at)
                if (key !in order) return@detectDragGesturesAfterLongPress
                first = key
                last = key
                finger = at
                press.long = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                // Held down once more, a chosen one is given back. What follows then only adds.
                before = if (key in now) now - key!! else now
                choose(if (key in now) before else before + key!!)
                moving = scope.follow(grid.scroll, { finger.y }, { size.height.toFloat() }, 72.dp.toPx(), 1_400.dp.toPx(), ::reach)
            },
            onDragEnd = ::stop,
            onDragCancel = ::stop,
            onDrag = { change, _ ->
                if (first == null) return@detectDragGesturesAfterLongPress
                change.consume()
                finger = change.position
                reach()
            },
        )
    }
}

/** Moves the list while the finger is within [zone] of its upper or lower end, the faster the nearer. */
private fun CoroutineScope.follow(scroll: ScrollableState, finger: () -> Float, height: () -> Float, zone: Float, speed: Float, onMoved: () -> Unit) = launch {
    var before = withFrameNanos { it }
    while (coroutineContext.isActive) {
        val time = withFrameNanos { it }
        val seconds = (time - before) / 1e9f
        before = time
        val edge = minOf(zone, height() * 0.15f)
        val y = finger()
        val push = when {
            y < edge -> (y - edge) / edge
            y > height() - edge -> (y - height() + edge) / edge
            else -> 0f
        }.coerceIn(-1f, 1f)
        if (push != 0f && scroll.scrollBy(push * speed * seconds) != 0f) onMoved()
    }
}

/** Two fingers make the cells larger or smaller, one step at a time. [onStep] gets 1 for larger. One finger still scrolls. */
@Composable
fun Modifier.pinchCells(onStep: (Int) -> Unit): Modifier {
    val step by rememberUpdatedState(onStep)
    val haptics = LocalHapticFeedback.current
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    zoom *= event.calculateZoom()
                    event.changes.forEach { it.consume() }
                    val to = if (zoom > 1.28f) 1 else if (zoom < 0.78f) -1 else 0
                    if (to != 0) {
                        zoom = 1f
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        step(to)
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}
