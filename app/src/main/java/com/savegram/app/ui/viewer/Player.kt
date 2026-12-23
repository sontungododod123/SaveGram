package com.savegram.app.ui.viewer

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.savegram.app.R
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.theme.Brand
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Without the focus for keyboards. When a view that has it is taken out, Android looks for the next one at once, and Compose, which
 * is just changing the screen, cannot answer: the app would crash whenever a video is left.
 */
internal fun playerView(context: Context) = PlayerView(context).apply {
    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    focusable = View.NOT_FOCUSABLE
    useController = false
    keepScreenOn = true
}

/** The shared [client] brings the headers and cookies the video servers insist on. */
@OptIn(UnstableApi::class)
internal fun newPlayer(context: Context, client: OkHttpClient): ExoPlayer =
    ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))))
        // Music from another app stops meanwhile, and nothing goes on aloud when the headphones are pulled out.
        .setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()

/** Plays the file at [uri] from the beginning. */
internal fun Player.start(uri: String, loop: Boolean) {
    setMediaItem(MediaItem.fromUri(uri))
    repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF // round and round, as in the apps the videos come from
    setPlaybackSpeed(1f)
    playWhenReady = true
    prepare()
}

/** Shows what [player] plays, and [poster] until it does. */
@Composable
internal fun Screen(player: Player, onFail: () -> Unit, modifier: Modifier = Modifier, poster: @Composable () -> Unit) {
    var covered by remember(player) { mutableStateOf(true) }
    val fail by rememberUpdatedState(onFail)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                covered = false
            }

            // Sound has no first frame.
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) covered = false
            }

            override fun onPlayerError(error: PlaybackException) = fail()
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    Box(modifier) {
        AndroidView({ playerView(it).apply { this.player = player } }, Modifier.fillMaxSize(), onRelease = { it.player = null })
        if (covered) poster()
    }
}

/** A file with a player of its own, which stops with the screen. */
@Composable
internal fun VideoPlayer(uri: String, client: OkHttpClient, onPlayer: (Player?) -> Unit, onFail: () -> Unit, modifier: Modifier = Modifier, loop: Boolean = true, poster: @Composable () -> Unit) {
    val context = LocalContext.current
    val player = remember { newPlayer(context, client) }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    DisposableEffect(player) {
        player.start(uri, loop)
        onPlayer(player)
        onDispose {
            onPlayer(null)
            player.release()
        }
    }
    Screen(player, onFail, modifier, poster)
}

/** Where a player is. The times, in milliseconds, change all the time and should be read while drawing. */
@Stable
class Clock {
    var position by mutableLongStateOf(0L)
    var length by mutableLongStateOf(0L)

    /** It plays, or will as soon as it can. */
    var playing by mutableStateOf(false)
    val part: Float get() = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f
}

@Composable
fun rememberClock(player: Player?): Clock {
    val clock = remember { Clock() }
    // Android stops it as well, when another app comes to the front or the headphones are pulled out.
    DisposableEffect(player) {
        clock.playing = player?.playWhenReady == true
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                clock.playing = playWhenReady
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(player) {
        val now = player ?: return@LaunchedEffect
        while (true) {
            clock.position = now.currentPosition.coerceAtLeast(0)
            clock.length = now.duration.coerceAtLeast(0) // unknown is a negative number
            delay(if (clock.playing) 33 else 150)
        }
    }
    return clock
}

/** Back where the drag began, letting go changes nothing. */
private const val NEAR = 0.015f

/**
 * A thin line that grows under the finger and then moves the picture along with it. [onHold] tells when, so that everything else can get out of the way.
 * [always] shows it thicker from the start.
 */
@OptIn(UnstableApi::class)
@Composable
fun SeekBar(clock: Clock, player: Player?, modifier: Modifier = Modifier, always: Boolean = false, onHold: (Boolean) -> Unit = {}) {
    val haptics = LocalHapticFeedback.current
    val hold by rememberUpdatedState(onHold)
    var held by remember { mutableStateOf(false) }
    var place by remember { mutableFloatStateOf(0f) }
    var start by remember { mutableFloatStateOf(0f) }
    val back = held && abs(place - start) < NEAR && start > 0f
    val thick = animateDpAsState(if (held) 10.dp else if (always) 4.dp else 3.dp, Motion.grow, label = "bar")
    val name = stringResource(R.string.seek)
    fun release(cancel: Boolean) {
        if (!held) return
        if (cancel || abs(place - start) < NEAR) player?.seekTo((start * clock.length).toLong())
        (player as? ExoPlayer)?.isScrubbingModeEnabled = false
        held = false
        hold(false)
    }
    Box(modifier.fillMaxWidth(), Alignment.BottomCenter) {
        AnimatedVisibility(held, Modifier.padding(bottom = 52.dp), Motion.swapIn, Motion.swapOut) {
            Text(
                if (back) stringResource(R.string.seek_cancel) else "${time((place * clock.length).toLong())} / ${time(clock.length)}",
                Modifier.clip(CircleShape).background(Scrim).padding(horizontal = 20.dp, vertical = 10.dp), Color.White, style = MaterialTheme.typography.headlineSmall,
            )
        }
        Box(
            Modifier.fillMaxWidth().height(40.dp)
                .semantics {
                    contentDescription = name
                    progressBarRangeInfo = ProgressBarRangeInfo(clock.part, 0f..1f)
                    setProgress { to -> player?.seekTo((to * clock.length).toLong()); true }
                }
                .pointerInput(player) { detectTapGestures { at -> if (clock.length > 0) player?.seekTo((at.x / size.width * clock.length).toLong()) } }
                .pointerInput(player) {
                    var ticked = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (clock.length == 0L) return@detectHorizontalDragGestures
                            start = clock.part
                            place = start
                            ticked = true
                            held = true
                            hold(true)
                            (player as? ExoPlayer)?.isScrubbingModeEnabled = true
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        },
                        onDragEnd = { release(false) }, onDragCancel = { release(true) },
                    ) { change, by ->
                        if (!held) return@detectHorizontalDragGestures
                        change.consume()
                        place = (place + by / size.width).coerceIn(0f, 1f)
                        val near = abs(place - start) < NEAR
                        if (near && !ticked) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        ticked = near
                        player?.seekTo((place * clock.length).toLong())
                    }
                }
                .drawBehind {
                    val line = thick.value.toPx()
                    val y = size.height - 12.dp.toPx() - line / 2
                    val part = if (held) place else clock.part
                    val corner = CornerRadius(line / 2)
                    drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(0f, y), Size(size.width, line), corner)
                    drawRoundRect(Color.White, Offset(0f, y), Size(size.width * part, line), corner)
                    if (held || always) drawCircle(Color.White, line * if (held) 0.9f else 1.6f, Offset(size.width * part, y + line / 2))
                },
        )
    }
}

internal fun time(millis: Long): String = duration((millis / 1000).toInt()) ?: "0:00"

/** What the fingers can do on a video: [onTap], [onDouble] with the place, and holding for double [speed]. */
@Composable
internal fun Modifier.watch(player: Player?, onFast: (Boolean) -> Unit, onDouble: (Offset, Size) -> Unit, speed: () -> Float = { 1f }, onTap: () -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    val double by rememberUpdatedState(onDouble)
    val fast by rememberUpdatedState(onFast)
    val normal by rememberUpdatedState(speed)
    val haptics = LocalHapticFeedback.current
    return pointerInput(player) {
        var hurried = false
        detectTapGestures(
            onPress = {
                tryAwaitRelease()
                if (hurried) {
                    player?.setPlaybackSpeed(normal())
                    fast(false)
                }
                hurried = false
            },
            onLongPress = {
                if (player?.isPlaying != true) return@detectTapGestures
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                hurried = true
                player.setPlaybackSpeed(2f)
                fast(true)
            },
            onDoubleTap = { double(it, Size(size.width.toFloat(), size.height.toFloat())) },
            onTap = { tap() },
        )
    }
}

/** Pulled down far enough, or thrown, the page closes. [onAlpha] is for what lies behind it. */
@Composable
internal fun Modifier.pullToClose(onAlpha: (Float) -> Unit, onClose: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val down = remember { Animatable(0f) }
    var height by remember { mutableFloatStateOf(1f) }
    val far = height * 0.2f
    val state = rememberDraggableState { by ->
        val to = (down.value + by).coerceAtLeast(0f)
        if (down.value < far && to >= far) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        scope.launch { down.snapTo(to) }
        onAlpha((1f - to / height * 1.6f).coerceIn(0.3f, 1f))
    }
    return draggable(
        state, Orientation.Vertical,
        onDragStopped = { speed ->
            if (down.value > far || (speed > 2_400f && down.value > 0f)) onClose()
            else down.animateTo(0f, Motion.snappy) { onAlpha((1f - value.coerceAtLeast(0f) / height * 1.6f).coerceIn(0.3f, 1f)) }
        },
    ).graphicsLayer {
        height = size.height.coerceAtLeast(1f)
        translationY = down.value
        scaleX = 1f - (down.value / height * 0.5f).coerceIn(0f, 0.2f)
        scaleY = scaleX
    }
}

/** For a sound there is nothing to see, so five bars dance while it plays. */
@Composable
internal fun SoundPicture(playing: Boolean, modifier: Modifier = Modifier) {
    val dance = rememberInfiniteTransition(label = "sound")
    val color = Brand.typeColor(com.savegram.app.domain.model.MediaType.AUDIO, dark = true)
    Row(modifier.fillMaxSize(), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        BARS.forEach { (from, to, millis) ->
            val high = if (playing) dance.animateFloat(from, to, infiniteRepeatable(tween(millis, easing = LinearEasing), RepeatMode.Reverse), label = "bar") else null
            Box(
                Modifier.size(18.dp, 150.dp).graphicsLayer {
                    scaleY = high?.value ?: 0.16f
                    transformOrigin = TransformOrigin.Center
                }.background(color, CircleShape),
            )
        }
    }
}

private val BARS = listOf(Triple(0.25f, 0.7f, 420), Triple(0.4f, 1f, 340), Triple(0.3f, 0.85f, 510), Triple(0.2f, 0.95f, 380), Triple(0.3f, 0.65f, 460))

/** One of the small notes in the upper part of a video. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.clip(CircleShape).background(Scrim).padding(horizontal = 16.dp, vertical = 8.dp), Color.White, style = MaterialTheme.typography.labelLarge)
