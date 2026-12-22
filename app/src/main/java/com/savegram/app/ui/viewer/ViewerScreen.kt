package com.savegram.app.ui.viewer

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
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
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.sharedMedia
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@HiltViewModel
class ViewerViewModel @Inject constructor(val client: OkHttpClient) : ViewModel()

/** Full screen view of a saved file or, before downloading, of its remote URL. */
@Composable
fun ViewerScreen(uri: String, type: MediaType, thumbnail: String, go: Navigator, vm: ViewerViewModel = hiltViewModel()) {
    var showChrome by remember { mutableStateOf(true) }
    var backdropAlpha by remember { mutableFloatStateOf(1f) }
    var closing by remember { mutableStateOf(false) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun close() {
        // Still on screen while it shrinks: a second tap must not leave the screen below as well.
        if (closing) return
        closing = true
        go.back()
    }
    PredictiveBackHandler(!closing) { gesture ->
        try {
            gesture.collect { pull.snapTo(it.progress) }
            close()
        } finally {
            scope.launch { pull.animateTo(0f, Motion.snappy) }
        }
    }
    val shared = LocalSharedMedia.current
    val moving = shared != null && (shared.transition.isTransitionActive || shared.screen.transition.run { currentState != targetState })

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = backdropAlpha * (1f - 0.4f * pull.value)) }) {
        Box(
            Modifier.fillMaxSize().sharedMedia(uri, fullScreen = true).graphicsLayer {
                scaleX = 1f - 0.1f * pull.value
                scaleY = scaleX
                // Springing back it passes zero for a moment, and a negative corner is an error.
                shape = RoundedCornerShape(32.dp * pull.value.coerceAtLeast(0f))
                clip = pull.value > 0f
            }.drawBehind { if (pull.value > 0f) drawRect(Color.Black, alpha = backdropAlpha) },
        ) {
            when {
                type == MediaType.IMAGE -> ZoomableImage(
                    model = rememberFile(uri, thumbnail),
                    onTap = { showChrome = !showChrome },
                    onBackdropAlpha = { backdropAlpha = it },
                    onDismiss = ::close,
                )
                // A video surface cannot take part in the transition: it would flash black.
                moving -> Poster(thumbnail, type)
                else -> VideoPlayer(uri, vm.client) { Poster(thumbnail, type) }
            }
        }
        AnimatedVisibility(
            visible = showChrome || type != MediaType.IMAGE,
            enter = Motion.swapIn,
            exit = Motion.swapOut,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
        ) {
            IconButton(
                ::close,
                Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
            ) {
                Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White)
            }
        }
    }
}

/** The file itself, with the thumbnail that is already in memory shown until it has loaded. */
@Composable
private fun rememberFile(uri: String, thumbnail: String): ImageRequest {
    val context = LocalContext.current
    return remember(uri, thumbnail) { ImageRequest.Builder(context).data(uri).placeholderMemoryCacheKey(thumbnail).build() }
}

@Composable
private fun Poster(thumbnail: String, type: MediaType) {
    if (type == MediaType.AUDIO) MediaThumb(null, type, Modifier.fillMaxSize())
    else AsyncImage(rememberFile(thumbnail, thumbnail), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
}

@Composable
private fun ZoomableImage(
    model: ImageRequest,
    onTap: () -> Unit,
    onBackdropAlpha: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var targetScale by remember { mutableFloatStateOf(1f) }
    var targetOffset by remember { mutableStateOf(Offset.Zero) }
    var dismissY by remember { mutableFloatStateOf(0f) }

    val transform = rememberTransformableState { zoom, pan, _ ->
        val nextScale = (targetScale * zoom).coerceIn(1f, 6f)
        if (nextScale <= 1.02f && zoom == 1f && dismissY != 0f || (nextScale <= 1.02f && zoom == 1f && pan.y > 0f)) {
            dismissY = (dismissY + pan.y).coerceAtLeast(0f)
            onBackdropAlpha((1f - dismissY / 600f).coerceIn(0.3f, 1f))
        } else {
            targetScale = nextScale
            targetOffset = if (targetScale == 1f) Offset.Zero else targetOffset + pan
        }
    }

    val gesturing = transform.isTransformInProgress
    LaunchedEffect(gesturing) {
        if (!gesturing && dismissY != 0f) {
            if (abs(dismissY) > 200f) {
                onDismiss()
            } else {
                dismissY = 0f
                onBackdropAlpha(1f)
            }
        }
    }

    val scale by animateFloatAsState(
        targetScale * (1f - (dismissY / 1400f).coerceIn(0f, 0.2f)),
        if (gesturing) snap() else Motion.snappy,
        label = "viewerScale",
    )
    val offset by animateOffsetAsState(
        targetOffset + Offset(0f, dismissY),
        if (gesturing) snap() else Motion.offsetSnappy,
        label = "viewerOffset",
    )

    AsyncImage(
        model,
        null,
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        dismissY = 0f
                        onBackdropAlpha(1f)
                        targetScale = if (targetScale > 1.05f) 1f else 2.5f
                        targetOffset = Offset.Zero
                    },
                )
            }
            .transformable(transform)
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y,
            ),
        contentScale = ContentScale.Fit,
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(uri: String, client: OkHttpClient, poster: @Composable () -> Unit) {
    val context = LocalContext.current
    val player = remember {
        // The shared client brings the headers and cookies the video servers insist on.
        val source = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            playWhenReady = true
            prepare()
        }
    }
    var covered by remember { mutableStateOf(true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                covered = false
            }

            // Sound has no first frame, and after an error the controls have to be reachable.
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) covered = false
            }

            override fun onPlayerError(error: PlaybackException) {
                covered = false
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ PlayerView(it).apply { this.player = player } }, Modifier.fillMaxSize())
    if (covered) poster()
}
