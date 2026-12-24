package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savegram.app.ui.theme.Field

/**
 * The ring around the picture of a page. With new stories it has the colours of the platform, which go round when they come into view and then rest: a
 * list full of rings that never stop would keep the phone drawing. [news] sets them off again.
 */
@Composable
fun Modifier.ring(field: Field, quiet: Color, lively: Boolean, news: Any? = lively, width: Dp = 3.dp): Modifier {
    val curtain = LocalCurtain.current
    val turn = remember { Animatable(0f) }
    LaunchedEffect(news) {
        if (!lively) return@LaunchedEffect
        curtain.opened()
        turn.snapTo(0f)
        turn.animateTo(720f, Motion.orbit)
    }
    return drawBehind {
        val line = width.toPx()
        val radius = (size.minDimension - line) / 2
        if (!lively) drawCircle(quiet, radius, style = Stroke(line * 0.75f))
        else rotate(turn.value) { drawCircle(Brush.sweepGradient(listOf(field.first, field.base, field.second, field.base, field.first)), radius, style = Stroke(line)) }
    }
}

/** "+3" on the corner of something, for as long as there is anything new. It jumps in, and once more with every further one. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    // While it leaves, it still says how many there were.
    var last by remember { mutableIntStateOf(count) }
    if (count > 0) last = count
    // What it sits on does not grow with the size of the text either.
    val size = with(LocalDensity.current) { 12.dp.toSp() }
    AnimatedVisibility(count > 0, modifier, enter = Motion.iconIn, exit = Motion.iconOut) {
        AnimatedCount(
            last,
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.error).widthIn(min = 22.dp).padding(horizontal = 5.dp, vertical = 2.dp),
            MaterialTheme.typography.labelMedium.copy(fontSize = size, lineHeight = size * 1.2f, textAlign = TextAlign.Center), MaterialTheme.colorScheme.onError,
            // A check only reads the first page of a list, so large numbers would not be true.
        ) { if (it > 9) "9+" else "+$it" }
    }
}
