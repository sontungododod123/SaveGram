package com.savegram.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.savegram.app.ui.theme.Field
import kotlin.math.hypot

/** The arrow and the tray of the app's icon, see drawable/ic_launcher_foreground. */
private class Mark {
    val arrow = PathParser().parsePathString("M50,32h8v24.5l9.2,-9.2 5.6,5.6L54,71.7 35.2,52.9l5.6,-5.6L50,56.5z").toPath()
    val tray = PathParser().parsePathString("M36,74h36a3.5,3.5 0,0 1,0 7h-36a3.5,3.5 0,0 1,0 -7z").toPath()
}

private const val MARK_LEFT = 32.5f
private const val MARK_TOP = 32f
private const val MARK_HEIGHT = 49f

/** How far the arrow hangs above the tray while there is nothing to fetch, in units of the icon. */
private const val LIFT = 9f

/**
 * Fills the background with [field] and the app's mark, cut off on the right. The mark has the colour of the block; only
 * where it is printed out of register do the other two colours show. Another [field] floods the block from the bottom.
 * [caught]: the arrow has dropped into the tray. [place] is where the mark stands, from the top, 0, to the bottom, 1.
 */
@Composable
fun Modifier.colorField(field: Field, caught: Boolean = false, place: Float = 0.42f): Modifier {
    val mark = remember { Mark() }
    val clip = remember { Path() }
    var below by remember { mutableStateOf(field) }
    var above by remember { mutableStateOf(field) }
    val flood = remember { Animatable(1f) }
    val drop = remember { Animatable(if (caught) 1f else 0f) }
    LaunchedEffect(field) {
        if (field == above) return@LaunchedEffect
        below = above
        above = field
        flood.snapTo(0f)
        flood.animateTo(1f, Motion.flood)
    }
    LaunchedEffect(caught) { drop.animateTo(if (caught) 1f else 0f, Motion.drop) }
    return drawBehind {
        val lift = LIFT * (1f - drop.value)
        if (flood.value < 1f) {
            print(below, mark, lift, place)
            clip.reset()
            clip.addOval(Rect(Offset(size.width / 2, size.height), hypot(size.width / 2, size.height) * flood.value))
            clipPath(clip) { print(above, mark, lift, place) }
        } else {
            print(above, mark, lift, place)
        }
    }
}

private fun DrawScope.print(field: Field, mark: Mark, lift: Float, place: Float) {
    drawRect(field.base)
    // As high as the block, but never so wide that it runs under the words on the left.
    val scale = minOf(size.height * 0.92f / MARK_HEIGHT, size.width * 0.62f / MARK_HEIGHT)
    val left = size.width - scale * 30f
    val top = (size.height - scale * MARK_HEIGHT) * place
    val shift = 5.dp.toPx() / scale
    listOf(field.first to -shift, field.second to shift, field.base to 0f).forEach { (color, by) ->
        withTransform({
            translate(left, top)
            scale(scale, scale, Offset.Zero)
            translate(by - MARK_LEFT, by * 0.4f - MARK_TOP)
        }) {
            drawPath(mark.tray, color)
            withTransform({ translate(0f, -lift) }) { drawPath(mark.arrow, color) }
        }
    }
}
