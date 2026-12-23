package com.savegram.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.Mark
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Stand
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.print
import com.savegram.app.ui.theme.LocalOwnField
import com.savegram.app.ui.theme.isDark

internal enum class Tab(val route: String, val label: Int, val selectedIcon: ImageVector, val unselectedIcon: ImageVector) {
    HOME("home", R.string.tab_downloads, Icons.Filled.Download, Icons.Outlined.Download),
    HISTORY("history", R.string.tab_history, Icons.Filled.History, Icons.Outlined.History),
    LIBRARY("library", R.string.tab_library, Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary),
    SETTINGS("settings", R.string.tab_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
}

/** What the dock and Android's own bar cover at the bottom of the tabs. Their lists end that much earlier. */
val LocalDockRoom = compositionLocalOf { 0.dp }

internal val LocalDockHidden = staticCompositionLocalOf { mutableStateOf(false) }

/** Something else takes the place of the dock while [hidden]. */
@Composable
fun HideDock(hidden: Boolean) {
    val state = LocalDockHidden.current
    DisposableEffect(hidden) {
        state.value = hidden
        onDispose { state.value = false }
    }
}

private val THICK = 64.dp
private val ROUND = 58.dp

/** How far the round button stands out over the bar. */
private val RISE = 12.dp

/** Room for the dock with some air around it, without Android's own bar. */
val DockRoom: Dp = THICK + 20.dp

/**
 * The four tabs, and between them the app's mark. That one fetches what was copied, from wherever somebody is, and shows how far the queue is: the arrow
 * comes down as the files do. [upright]: at the side of a low window instead of below it.
 */
@Composable
internal fun Dock(selected: Tab?, left: Int, share: () -> Float?, upright: Boolean, flights: Flights, onTab: (Tab) -> Unit, onFetch: () -> Unit, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.isDark
    // Where the middle of each tab is, along the bar.
    val places = remember(upright) { mutableStateMapOf<Tab, Float>() }
    val goal = places[selected]
    // One end hurries ahead, the other follows: the light stretches on its way.
    val first = animateFloatAsState(goal ?: 0f, if (goal == null) Motion.still else Motion.lead, label = "first")
    val second = animateFloatAsState(goal ?: 0f, if (goal == null) Motion.still else Motion.follow, label = "second")
    val light = Color.White.copy(alpha = 0.17f)
    val item: @Composable (Tab, Modifier) -> Unit = { tab, place ->
        DockItem(
            tab, tab == selected, left, flights,
            place.onPlaced { places[tab] = it.boundsInParent().run { if (upright) center.y else center.x } }, { onTab(tab) },
        )
    }
    val button: @Composable () -> Unit = { FetchButton(share, onFetch) }
    val halves = Tab.entries.chunked(2)
    Surface(
        modifier.then(if (upright) Modifier.width(72.dp) else Modifier.widthIn(max = 460.dp).height(THICK)),
        shape = CircleShape, color = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondary, contentColor = Color.White,
        shadowElevation = if (dark) 0.dp else 10.dp,
    ) {
        val lit = Modifier.drawBehind {
            if (goal == null) return@drawBehind
            val from = minOf(first.value, second.value)
            val to = maxOf(first.value, second.value)
            val size = Size(56.dp.toPx(), 32.dp.toPx())
            val corner = CornerRadius(size.height / 2)
            if (upright) drawRoundRect(light, Offset((this.size.width - size.width) / 2, from - LIGHT_UP.toPx() - size.height / 2), Size(size.width, size.height + to - from), corner)
            else drawRoundRect(light, Offset(from - size.width / 2, this.size.height / 2 - LIGHT_UP.toPx() - size.height / 2), Size(size.width + to - from, size.height), corner)
        }
        if (upright) Column(lit.fillMaxSize().padding(vertical = 8.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
            halves[0].forEach { item(it, Modifier.weight(1f).fillMaxWidth()) }
            Box(Modifier.size(ROUND))
            halves[1].forEach { item(it, Modifier.weight(1f).fillMaxWidth()) }
        } else Row(lit.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            halves[0].forEach { item(it, Modifier.weight(1f).fillMaxHeight()) }
            Box(Modifier.width(ROUND + 4.dp))
            halves[1].forEach { item(it, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
    // Not inside the bar, which would cut off what stands out of it.
    Box(modifier.then(if (upright) Modifier.width(72.dp) else Modifier.height(THICK)), Alignment.Center) { Box(if (upright) Modifier else Modifier.offset(y = -RISE)) { button() } }
}

/** How far above the middle of a tab its symbol is; the name stands below. */
private val LIGHT_UP = 9.dp

@Composable
private fun DockItem(tab: Tab, selected: Boolean, left: Int, flights: Flights, modifier: Modifier, onClick: () -> Unit) {
    val scale = animateFloatAsState(if (selected) 1.06f else 1f, Motion.touch, label = "tab")
    // Something fell into it, as into the tray of the mark.
    val squash = remember { Animatable(0f) }
    if (tab == Tab.LIBRARY) LaunchedEffect(flights.landed) {
        if (flights.landed == 0) return@LaunchedEffect
        squash.snapTo(0.35f)
        squash.animateTo(0f, Motion.drop)
    }
    val words = if (left > 0) pluralStringResource(R.plurals.files_left, left, left) else null
    Column(
        modifier.selectable(selected, remember { MutableInteractionSource() }, ripple(bounded = false, radius = 36.dp, color = Color.White), role = Role.Tab, onClick = onClick),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        BadgedBox({
            // The list itself says it better.
            if (tab == Tab.HOME && !selected && words != null) Badge(
                Modifier.semantics { contentDescription = words }, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
            ) { Text(if (left > 99) "99+" else "$left") }
        }) {
            Icon(
                if (selected) tab.selectedIcon else tab.unselectedIcon, null,
                Modifier.size(24.dp).then(if (tab == Tab.LIBRARY) Modifier.onGloballyPositioned { flights.goal = it.boundsInRoot() } else Modifier).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = scale.value * (1f + squash.value * 0.6f)
                    scaleY = scale.value * (1f - squash.value)
                },
                tint = Color.White.copy(alpha = if (selected) 1f else 0.78f),
            )
        }
        Box(Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp)) {
            val style = MaterialTheme.typography.labelMedium.copy(color = Color.White.copy(alpha = if (selected) 1f else 0.78f))
            CompositionLocalProvider(LocalTextStyle provides style) { FittingText(stringResource(tab.label)) }
        }
    }
}

@Composable
private fun FetchButton(share: () -> Float?, onClick: () -> Unit) {
    val field = LocalOwnField.current
    val mark = remember { Mark() }
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val now = share()
    // The arrow hangs over the tray by what is still missing, and drops under the finger.
    val lift = animateFloatAsState(if (pressed) 0f else 1f - (now ?: 0f), Motion.drop, label = "lift")
    val scale = animateFloatAsState(if (pressed) 0.92f else 1f, Motion.touch, label = "press")
    val part = animateFloatAsState(now ?: 0f, Motion.progress, label = "share")
    val seen = animateFloatAsState(if (now == null) 0f else 1f, Motion.rowIn, label = "ring")
    val label = stringResource(R.string.shortcut_paste)
    val state = now?.let { stringResource(R.string.percent_done, (it * 100).toInt()) }
    val ring = MaterialTheme.colorScheme.tertiaryContainer
    Box(
        Modifier.size(ROUND).graphicsLayer { scaleX = scale.value; scaleY = scale.value }.shadow(8.dp, CircleShape).clip(CircleShape).background(field.base)
            .clickable(touches, ripple(color = Color.White), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; if (state != null) stateDescription = state },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = size.width / 108f * 1.12f
            val at = Stand((size.width - Mark.WIDTH * unit) / 2, (size.height - (Mark.HEIGHT - Mark.LIFT) * unit) / 2, unit)
            print(field, mark, at, Mark.LIFT * lift.value, Color.White, spread = 0.26f)
            val line = 3.5.dp.toPx()
            val box = Size(size.width - line, size.height - line)
            val start = Offset(line / 2, line / 2)
            drawArc(Color.White.copy(alpha = 0.25f), 0f, 360f, false, start, box, seen.value, Stroke(line))
            drawArc(ring, -90f, 360f * part.value, false, start, box, seen.value, Stroke(line, cap = StrokeCap.Round))
        }
    }
}

/** Pictures of files that have just been saved, on their way from the queue into the library. */
@Stable
class Flights {
    internal class Flight(val id: Long, val picture: Any?, val from: Rect)

    internal val going = mutableStateListOf<Flight>()

    /** The symbol of the library in the dock. */
    internal var goal by mutableStateOf(Rect.Zero)

    /** How many have arrived. */
    internal var landed by mutableIntStateOf(0)
        private set

    /** [from] is where the picture is now, in the window. When many files finish at once, a few of them stand for all. */
    fun start(id: Long, picture: Any?, from: Rect) {
        if (goal.isEmpty || from.isEmpty || going.size >= 3 || going.any { it.id == id }) return
        going += Flight(id, picture, from)
    }

    internal fun land(flight: Flight) {
        going -= flight
        landed++
    }
}

val LocalFlights = staticCompositionLocalOf<Flights?> { null }

@Composable
internal fun BoxScope.FlightLayer(flights: Flights) {
    val density = LocalDensity.current
    flights.going.forEach { flight ->
        key(flight.id) {
            val way = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                way.animateTo(1f, Motion.flight)
                flights.land(flight)
            }
            val size = with(density) { flight.from.size.width.toDp() to flight.from.size.height.toDp() }
            AsyncImage(
                flight.picture, null,
                Modifier.align(Alignment.TopStart).size(size.first, size.second).clearAndSetSemantics {}.graphicsLayer {
                    val part = way.value
                    val to = flights.goal.center
                    val start = flight.from.center
                    // First up, then down into the tab.
                    val high = minOf(start.y, to.y) - 90.dp.toPx()
                    val middle = Offset(lerp(start.x, to.x, 0.45f), high)
                    val one = Offset(lerp(start.x, middle.x, part), lerp(start.y, middle.y, part))
                    val two = Offset(lerp(middle.x, to.x, part), lerp(middle.y, to.y, part))
                    translationX = lerp(one.x, two.x, part) - this.size.width / 2
                    translationY = lerp(one.y, two.y, part) - this.size.height / 2
                    val small = flights.goal.width / this.size.width * 0.8f
                    scaleX = lerp(1f, small, part * part)
                    scaleY = scaleX
                    rotationZ = -14f * part
                    alpha = 1f - ((part - 0.85f) / 0.15f).coerceIn(0f, 1f)
                    shape = RoundedCornerShape(ThumbCorner)
                    clip = true
                }.background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
