package com.savegram.app.ui.viewer

import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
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
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.common.toastQueued
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** A page of the viewer. [request] is set for what is not downloaded yet, [mime] for what is. */
data class Preview(
    val uri: String,
    val type: MediaType,
    /** The picture shown where the viewer opens from. It stands in until the file itself is there. */
    val thumbnail: String = uri,
    /** For a video: what is shown until it plays. */
    val poster: String = thumbnail,
    val mime: String? = null,
    val request: DownloadRequest? = null,
)

@HiltViewModel
class ViewerViewModel @Inject constructor(
    val client: OkHttpClient,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)

    fun download(request: DownloadRequest) {
        viewModelScope.launch {
            val config = settings.settings.first()
            val variant = request.variant ?: request.item.pick(config.quality, config.watermark)
            queued.value = downloads.enqueue(listOf(request.copy(variant = variant)), skipExisting = false)
        }
    }
}

/** Full screen view of saved files or, before downloading, of their remote addresses. */
@Composable
fun ViewerScreen(previews: List<Preview>, start: Int, go: Navigator, vm: ViewerViewModel = hiltViewModel()) {
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberDownloadGate()
    val pager = rememberPagerState(start) { previews.size }
    val current = previews[pager.settledPage]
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
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    PredictiveBackHandler(!closing) { gesture ->
        try {
            gesture.collect { pull.snapTo(it.progress) }
            close()
        } finally {
            scope.launch { pull.animateTo(0f, Motion.snappy) }
        }
    }
    // The clock and the battery would be dark on black in the light theme.
    val view = LocalView.current
    val window = LocalActivity.current?.window
    DisposableEffect(window, closing) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars == true
        fun icons(dark: Boolean) = bars?.run { isAppearanceLightStatusBars = dark; isAppearanceLightNavigationBars = dark }
        if (!closing) icons(dark = false)
        onDispose { icons(before) }
    }
    LaunchedEffect(pager.settledPage) { showChrome = true }
    val shared = LocalSharedMedia.current
    val moving = shared != null && (shared.transition.isTransitionActive || shared.screen.transition.run { currentState != targetState })

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = backdropAlpha * (1f - 0.4f * pull.value)) }) {
        HorizontalPager(
            pager,
            // Closing shrinks into the thumbnail of the page that is open by then.
            Modifier.fillMaxSize().sharedMedia(current.uri, fullScreen = true).graphicsLayer {
                scaleX = 1f - 0.1f * pull.value
                scaleY = scaleX
                // Springing back it passes zero for a moment, and a negative corner is an error.
                shape = RoundedCornerShape(32.dp * pull.value.coerceAtLeast(0f))
                clip = pull.value > 0f
            }.drawBehind { if (pull.value > 0f) drawRect(Color.Black, alpha = backdropAlpha) },
            // The neighbours are ready before the finger gets there.
            beyondViewportPageCount = if (moving) 0 else 1,
            key = { previews[it].uri },
        ) { index ->
            Page(
                previews[index], active = index == pager.settledPage, moving, vm.client,
                onChrome = { showChrome = it ?: !showChrome }, onBackdropAlpha = { backdropAlpha = it }, onDismiss = ::close,
            )
        }
        AnimatedVisibility(
            visible = showChrome,
            enter = Motion.swapIn,
            exit = Motion.swapOut,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                RoundButton(Icons.Default.Close, R.string.close, ::close)
                if (previews.size > 1) {
                    Text(
                        "${pager.settledPage + 1} / ${previews.size}",
                        Modifier.clip(CircleShape).background(Scrim).padding(horizontal = 14.dp, vertical = 6.dp),
                        color = Color.White, style = MaterialTheme.typography.labelLarge,
                    )
                }
                val request = current.request
                when {
                    request == null -> RoundButton(Icons.Default.Share, R.string.share) {
                        context.shareFile(current.uri.toUri(), current.mime ?: "*/*")
                    }
                    request.item.key in downloaded -> RoundButton(Icons.Default.CheckCircle, R.string.already_saved) { context.toast(R.string.already_saved) }
                    else -> RoundButton(Icons.Default.Download, R.string.download) { gate { vm.download(request) } }
                }
            }
        }
    }
}

private val Scrim = Color.Black.copy(alpha = 0.5f)

@Composable
private fun RoundButton(icon: ImageVector, label: Int, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(48.dp).clip(CircleShape).background(Scrim)) { Icon(icon, stringResource(label), tint = Color.White) }

/**
 * [onChrome] shows or hides the buttons above the file; null switches. While [moving], a video is replaced by its picture: a
 * video surface cannot take part in a transition, it would flash black.
 */
@Composable
private fun Page(
    preview: Preview, active: Boolean, moving: Boolean, client: OkHttpClient,
    onChrome: (Boolean?) -> Unit, onBackdropAlpha: (Float) -> Unit, onDismiss: () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    when {
        failed -> Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Default.BrokenImage, null, Modifier.size(48.dp), tint = Color.White)
            Text(
                stringResource(if (preview.request == null) R.string.viewer_gone else R.string.viewer_failed),
                color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            )
            FilledTonalButton({ failed = false }) { Text(stringResource(R.string.retry)) }
        }
        preview.type == MediaType.IMAGE ->
            ZoomableImage(preview, active, { onChrome(null) }, onBackdropAlpha, onDismiss, onFail = { failed = true })
        // The controls of the player are at the very bottom, where the phone has its own.
        else -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            if (active && !moving) VideoPlayer(preview.uri, client, onChrome, onFail = { failed = true }) { Poster(preview) }
            else Poster(preview)
        }
    }
}

@Composable
private fun Poster(preview: Preview) {
    val context = LocalContext.current
    if (preview.type == MediaType.AUDIO) MediaThumb(null, preview.type, Modifier.fillMaxSize())
    else AsyncImage(
        remember(preview) { ImageRequest.Builder(context).data(preview.poster).placeholderMemoryCacheKey(preview.thumbnail).build() },
        null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
    )
}

@Composable
private fun ZoomableImage(
    preview: Preview,
    active: Boolean,
    onTap: () -> Unit,
    onBackdropAlpha: (Float) -> Unit,
    onDismiss: () -> Unit,
    onFail: () -> Unit,
) {
    val zoom = remember { Zoom() }
    var dismissY by remember { mutableFloatStateOf(0f) }
    var sharp by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var settling by remember { mutableStateOf<Job?>(null) }
    fun dismissBy(y: Float) {
        dismissY = y
        onBackdropAlpha((1f - y / zoom.view.height.coerceAtLeast(1f) * 1.6f).coerceIn(0.3f, 1f))
    }

    val transform = rememberTransformableState { centroid, factor, pan, _ ->
        settling?.cancel()
        if (!zoom.enlarged && factor == 1f && (pan.y > 0f || dismissY != 0f)) {
            dismissBy((dismissY + pan.y).coerceAtLeast(0f))
        } else {
            zoom.by(centroid, factor, pan)
            if (zoom.scale > 1.3f) sharp = true
        }
    }
    LaunchedEffect(transform.isTransformInProgress) {
        if (transform.isTransformInProgress || dismissY == 0f) return@LaunchedEffect
        if (dismissY > zoom.view.height * 0.1f) onDismiss()
        else animate(dismissY, 0f, animationSpec = Motion.snappy) { y, _ -> dismissBy(y.coerceAtLeast(0f)) }
    }
    // Whoever comes back to a picture finds it whole.
    LaunchedEffect(active) {
        if (active) return@LaunchedEffect
        settling?.cancel()
        zoom.to(1f, Offset.Zero)
    }

    val context = LocalContext.current
    AsyncImage(
        remember(preview, sharp) {
            ImageRequest.Builder(context).data(preview.uri).run {
                // First only as large as the screen, which is quick. All of it is loaded once somebody looks closer.
                if (sharp) placeholderMemoryCacheKey(preview.uri).size(MAX_PIXELS).precision(Precision.INEXACT)
                else placeholderMemoryCacheKey(preview.thumbnail)
            }.build()
        },
        null,
        Modifier
            .fillMaxSize()
            .onSizeChanged { zoom.view = it.toSize() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { point ->
                        settling?.cancel()
                        val scale = zoom.scale
                        val offset = zoom.offset
                        val next = if (zoom.enlarged) 1f else 2.5f
                        val target = zoom.around(point, next)
                        if (next > 1f) sharp = true
                        settling = scope.launch {
                            animate(0f, 1f, animationSpec = Motion.snappy) { part, _ ->
                                zoom.to(scale + (next - scale) * part, offset + (target - offset) * part)
                            }
                        }
                    },
                )
            }
            .transformable(transform, canPan = zoom::takes)
            .graphicsLayer {
                scaleX = zoom.scale * (1f - (dismissY / size.height * 0.5f).coerceIn(0f, 0.2f))
                scaleY = scaleX
                translationX = zoom.offset.x
                translationY = zoom.offset.y + dismissY
            },
        onSuccess = { zoom.picture = it.painter.intrinsicSize },
        onError = { onFail() },
        contentScale = ContentScale.Fit,
    )
}

/** Side of the largest picture that every phone can draw. */
private const val MAX_PIXELS = 4096

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(uri: String, client: OkHttpClient, onChrome: (Boolean) -> Unit, onFail: () -> Unit, poster: @Composable () -> Unit) {
    val context = LocalContext.current
    val player = remember {
        // The shared client brings the headers and cookies the video servers insist on.
        val source = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(source))
            // Music from another app stops meanwhile, and nothing goes on aloud when the headphones are pulled out.
            .setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build().apply {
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

            // Sound has no first frame.
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) covered = false
            }

            override fun onPlayerError(error: PlaybackException) = onFail()
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        {
            PlayerView(it).apply {
                this.player = player
                keepScreenOn = true
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { shown -> onChrome(shown == View.VISIBLE) })
            }
        },
        Modifier.fillMaxSize(),
    )
    if (covered) poster()
}
