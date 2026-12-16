package com.savegram.app.ui.viewer

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Motion
import dagger.hilt.android.lifecycle.HiltViewModel
import okhttp3.OkHttpClient
import javax.inject.Inject
import kotlin.math.abs

@HiltViewModel
class ViewerViewModel @Inject constructor(val client: OkHttpClient) : ViewModel()

/** Full screen view of a saved file or, before downloading, of its remote URL. */
@Composable
fun ViewerScreen(uri: String, type: MediaType, go: Navigator, vm: ViewerViewModel = hiltViewModel()) {
    var showChrome by remember { mutableStateOf(true) }
    var backdropAlpha by remember { mutableFloatStateOf(1f) }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = backdropAlpha))) {
        if (type == MediaType.IMAGE) {
            ZoomableImage(
                uri = uri,
                onTap = { showChrome = !showChrome },
                onBackdropAlpha = { backdropAlpha = it },
                onDismiss = go::back,
            )
        } else {
            Player(uri, vm.client)
        }
        AnimatedVisibility(
            visible = showChrome || type != MediaType.IMAGE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
        ) {
            IconButton(
                go::back,
                Modifier.size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
            ) {
                Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White)
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    uri: String,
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
        uri,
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
private fun Player(uri: String, client: OkHttpClient) {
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
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ PlayerView(it).apply { this.player = player } }, Modifier.fillMaxSize())
}
