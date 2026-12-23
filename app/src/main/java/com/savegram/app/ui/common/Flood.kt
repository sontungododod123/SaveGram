package com.savegram.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import com.savegram.app.ui.theme.Field
import kotlin.math.hypot

/** A new colour runs over the whole window from where it was chosen. Under its cover everything changes to it. */
@Stable
class Flood {
    internal class Wave(val from: Offset, val field: Field, val onCovered: () -> Unit)

    internal var wave by mutableStateOf<Wave?>(null)

    /** [from] is a place in the window. [onCovered] is called once nothing else can be seen. */
    fun start(from: Offset, field: Field, onCovered: () -> Unit) {
        if (wave == null) wave = Wave(from, field, onCovered)
    }
}

val LocalFlood = staticCompositionLocalOf { Flood() }

@Composable
fun FloodLayer(flood: Flood) {
    val wave = flood.wave ?: return
    val spread = remember(wave) { Animatable(0f) }
    val fade = remember(wave) { Animatable(1f) }
    LaunchedEffect(wave) {
        spread.animateTo(1f, Motion.flood)
        wave.onCovered()
        fade.animateTo(0f, Motion.gentle)
        flood.wave = null
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
        val reach = hypot(maxOf(wave.from.x, size.width - wave.from.x), maxOf(wave.from.y, size.height - wave.from.y))
        // The two other colours run a little ahead, like in the way into the app.
        listOf(wave.field.first to 1.25f, wave.field.second to 1.12f, wave.field.base to 1f).forEach { (color, ahead) ->
            drawCircle(color, reach * spread.value * ahead, wave.from)
        }
    }
}
