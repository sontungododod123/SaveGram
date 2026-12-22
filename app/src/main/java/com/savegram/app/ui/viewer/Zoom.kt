package com.savegram.app.ui.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isUnspecified
import kotlin.math.abs

/**
 * How far a picture is enlarged and where it has been moved to. Fingers change this many times a second, so it should only be
 * read while drawing: then nothing has to be composed again.
 */
class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set

    /** From the middle of the screen to the middle of the picture. */
    var offset by mutableStateOf(Offset.Zero)
        private set
    var view by mutableStateOf(Size.Zero)
    var picture by mutableStateOf(Size.Unspecified)
    val enlarged get() = scale > 1.02f

    /** How far the picture may be moved until its edge is reached. */
    private fun reach(scale: Float): Offset {
        val shown = if (picture.isUnspecified || view.isEmpty()) view else picture * minOf(view.width / picture.width, view.height / picture.height)
        return Offset((shown.width * scale - view.width).coerceAtLeast(0f) / 2, (shown.height * scale - view.height).coerceAtLeast(0f) / 2)
    }

    /** Where the picture has to be so that [point] stays under the finger when it is enlarged to [next]. */
    fun around(point: Offset, next: Float, pan: Offset = Offset.Zero): Offset {
        val fromCenter = point - view.center
        val moved = (offset - fromCenter) * (next / scale) + fromCenter + pan
        val reach = reach(next)
        return Offset(moved.x.coerceIn(-reach.x, reach.x), moved.y.coerceIn(-reach.y, reach.y))
    }

    fun by(centroid: Offset, zoom: Float, pan: Offset) {
        val next = (scale * zoom).coerceIn(1f, MAX)
        to(next, around(centroid, next, pan))
    }

    fun to(scale: Float, offset: Offset) {
        this.scale = scale.coerceIn(1f, MAX)
        this.offset = offset
    }

    /** Whether a finger moving by [pan] moves the picture. Otherwise it means something else, sideways the next page. */
    fun takes(pan: Offset): Boolean {
        val sideways = abs(pan.x) > abs(pan.y)
        if (!enlarged) return !sideways
        val room = reach(scale).x
        return !sideways || if (pan.x > 0) offset.x < room else offset.x > -room
    }

    private companion object {
        const val MAX = 6f
    }
}
