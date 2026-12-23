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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.savegram.app.ui.theme.Field
import kotlin.math.hypot

/** The arrow and the tray of the app's icon, see drawable/ic_launcher_foreground. */
internal class Mark {
    val arrow = PathParser().parsePathString("M50,32h8v24.5l9.2,-9.2 5.6,5.6L54,71.7 35.2,52.9l5.6,-5.6L50,56.5z").toPath()
    val tray = PathParser().parsePathString("M36,74h36a3.5,3.5 0,0 1,0 7h-36a3.5,3.5 0,0 1,0 -7z").toPath()

    companion object {
        const val LEFT = 32.5f
        const val TOP = 32f
        const val WIDTH = 43f
        const val HEIGHT = 49f

        /** Where the tray begins. */
        const val TRAY = 74f

        /** How far the arrow hangs above the tray while there is nothing to fetch, in units of the icon. */
        const val LIFT = 9f
    }
}

/** Where the mark stands: its upper left corner, and how large one unit of the icon is. */
internal data class Stand(val left: Float, val top: Float, val scale: Float)

/** On a block of this [size]. [place] is from the top, 0, to the bottom, 1. */
internal fun standIn(size: Size, place: Float = PLACE): Stand {
    // As high as the block, but never so wide that it runs under the words on the left.
    val scale = minOf(size.height * 0.92f / Mark.HEIGHT, size.width * 0.62f / Mark.HEIGHT)
    return Stand(size.width - scale * 30f, (size.height - scale * Mark.HEIGHT) * place, scale)
}

private const val PLACE = 0.42f

/** How far the two other colours are printed beside the mark. */
private val OFFSET = 5.dp

/**
 * Fills the background with [field] and the app's mark, cut off on the right. The mark has the colour of the block; only
 * where it is printed out of register do the other two colours show. Another [field] floods the block from the bottom.
 * [caught]: the arrow has dropped into the tray. [place] is where the mark stands, from the top, 0, to the bottom, 1. While files come in, the
 * arrow comes down with their [share].
 */
@Composable
fun Modifier.colorField(field: Field, caught: Boolean = false, place: Float = PLACE, share: Float? = null): Modifier {
    val mark = remember { Mark() }
    val clip = remember { Path() }
    var below by remember { mutableStateOf(field) }
    var above by remember { mutableStateOf(field) }
    val flood = remember { Animatable(1f) }
    val low = if (caught) 1f else share ?: 0f
    val drop = remember { Animatable(low) }
    LaunchedEffect(field) {
        if (field == above) return@LaunchedEffect
        below = above
        above = field
        flood.snapTo(0f)
        flood.animateTo(1f, Motion.flood)
    }
    LaunchedEffect(low) { drop.animateTo(low, Motion.drop) }
    return drawBehind {
        fun print(field: Field) {
            drawRect(field.base)
            print(field, mark, standIn(size, place), Mark.LIFT * (1f - drop.value))
        }
        if (flood.value < 1f) {
            print(below)
            clip.reset()
            clip.addOval(Rect(Offset(size.width / 2, size.height), hypot(size.width / 2, size.height) * flood.value))
            clipPath(clip) { print(above) }
        } else {
            print(above)
        }
    }
}

/**
 * The [mark] three times, the uppermost in the colour of its [face]. [lift] is how high the arrow hangs, in units of the icon, [spread] how far the
 * two other colours have moved apart, [squash] how much everything is pressed down onto its lower edge, and [arrow] how much of it can be seen.
 */
internal fun DrawScope.print(
    field: Field, mark: Mark, at: Stand, lift: Float, face: Color = field.base, spread: Float = 1f, squash: Float = 0f, arrow: Float = 1f,
) {
    val shift = OFFSET.toPx() / at.scale * spread
    listOf(field.first to -shift, field.second to shift, face to 0f).forEach { (color, by) ->
        withTransform({
            translate(at.left, at.top)
            scale(at.scale, at.scale, Offset.Zero)
            translate(by - Mark.LEFT, by * 0.4f - Mark.TOP)
            if (squash != 0f) scale(1f + squash * 0.5f, 1f - squash, Offset(Mark.LEFT + Mark.WIDTH / 2, Mark.TOP + Mark.HEIGHT))
        }) {
            drawPath(mark.tray, color)
            if (arrow > 0f) withTransform({ translate(0f, -lift) }) { drawPath(mark.arrow, color, arrow) }
        }
    }
}
