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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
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
import kotlin.math.abs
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
            key = { previews[it].uri },
        ) { index ->
            Page(
                previews[index], playing = !moving && index == pager.settledPage, vm.client,
                onTap = { showChrome = !showChrome }, onBackdropAlpha = { backdropAlpha = it }, onDismiss = ::close,
            )
        }
        AnimatedVisibility(
            // The controls of the video player come and go by themselves.
            visible = showChrome || current.type != MediaType.IMAGE,
            enter = Motion.swapIn,
            exit = Motion.swapOut,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(12.dp),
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

/** [playing] is false for a video that is still on its way in or out: a video surface cannot take part in a transition, it would flash black. */
@Composable
private fun Page(
    preview: Preview, playing: Boolean, client: OkHttpClient,
    onTap: () -> Unit, onBackdropAlpha: (Float) -> Unit, onDismiss: () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    when {
        failed -> Column(
            Modifier.fillMaxSize().padding(32.dp),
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
            ZoomableImage(rememberFile(preview.uri, preview.thumbnail), onTap, onBackdropAlpha, onDismiss, onFail = { failed = true })
        playing -> VideoPlayer(preview.uri, client, onFail = { failed = true }) { Poster(preview.thumbnail, preview.type) }
        else -> Poster(preview.thumbnail, preview.type)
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
    onFail: () -> Unit,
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
            // Sideways it is the next page that is wanted, unless the picture is enlarged.
            .transformable(transform, canPan = { targetScale > 1.02f || abs(it.y) > abs(it.x) })
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y,
            ),
        onError = { onFail() },
        contentScale = ContentScale.Fit,
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(uri: String, client: OkHttpClient, onFail: () -> Unit, poster: @Composable () -> Unit) {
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
    AndroidView({ PlayerView(it).apply { this.player = player; keepScreenOn = true } }, Modifier.fillMaxSize())
    if (covered) poster()
}
