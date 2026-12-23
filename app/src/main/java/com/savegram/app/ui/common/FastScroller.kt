package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A handle at the edge of a long list. While it is dragged, a label beside it says where the list is, by the [label] of a cell. Heights of cells nobody
 * has seen are not known, so the handle stands for the number of the cell and not for a distance.
 */
@Composable
fun FastScroller(state: LazyStaggeredGridState, label: (index: Int) -> String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val say by rememberUpdatedState(label)
    var held by remember { mutableStateOf(false) }
    var place by remember { mutableFloatStateOf(0f) }
    val far by remember { derivedStateOf { state.layoutInfo.run { totalItemsCount > visibleItemsInfo.size * 4 } } }
    val scrolled by remember {
        derivedStateOf { state.layoutInfo.run { (state.firstVisibleItemIndex.toFloat() / (totalItemsCount - visibleItemsInfo.size).coerceAtLeast(1)).coerceIn(0f, 1f) } }
    }
    // Goes away once the list has rested for a while.
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, held) {
        if (state.isScrollInProgress || held) seen = true
        else {
            delay(1_500)
            seen = false
        }
    }
    if (!far) return
    BoxWithConstraints(modifier.fillMaxHeight().width(200.dp).clearAndSetSemantics {}) {
        val room = with(LocalDensity.current) { (maxHeight - HANDLE).toPx() }.coerceAtLeast(1f)
        val top = { ((if (held) place else scrolled) * room).roundToInt() }
        AnimatedVisibility(seen, Modifier.align(Alignment.TopEnd).offset { IntOffset(0, top()) }, enter = Motion.swapIn, exit = Motion.swapOut) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(held, enter = Motion.fabIn, exit = Motion.fabOut) {
                    val words by remember { derivedStateOf { say(indexAt(place, state)) } }
                    Surface(Modifier.padding(end = 10.dp), CircleShape, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, shadowElevation = 4.dp) {
                        Text(words, Modifier.padding(horizontal = 18.dp, vertical = 11.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                }
                val thick by animateDpAsState(if (held) 9.dp else 5.dp, label = "handle")
                Box(
                    // Wider than what is seen of it, and there the back gesture has to wait.
                    Modifier.size(28.dp, HANDLE).systemGestureExclusion().pointerInput(state) {
                        var said = ""
                        fun go() {
                            val index = indexAt(place, state)
                            val words = say(index)
                            if (words != said) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            said = words
                            scope.launch { state.scrollToItem(index) }
                        }
                        detectVerticalDragGestures(
                            onDragStart = { place = scrolled; held = true; said = say(indexAt(place, state)) },
                            onDragEnd = { held = false }, onDragCancel = { held = false },
                        ) { change, by ->
                            change.consume()
                            place = (place + by / room).coerceIn(0f, 1f)
                            go()
                        }
                    },
                    Alignment.CenterEnd,
                ) { Box(Modifier.padding(end = 4.dp).width(thick).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary)) }
            }
        }
    }
}

private val HANDLE = 56.dp

private fun indexAt(place: Float, state: LazyStaggeredGridState): Int = (place * (state.layoutInfo.totalItemsCount - 1)).roundToInt().coerceAtLeast(0)
