package com.savegram.app.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.theme.Brand
import kotlinx.coroutines.delay

/** The saved photos and videos one below the other, as in the apps they come from. A swipe leads to the next one. [moving]: the screen itself slides. */
@Composable
fun FeedScreen(previews: List<Preview>, go: Navigator, moving: Boolean = false, vm: ViewerViewModel = hiltViewModel()) {
    val pager = rememberPagerState { previews.size }
    // The last one was deleted in the viewer.
    LaunchedEffect(previews.isEmpty()) { if (previews.isEmpty()) go.leave("feed") }
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { previews[it].uri }) { index ->
            val preview = previews[index]
            FeedPage(preview, active = index == pager.settledPage && !moving, liked = preview.uri in favourites, vm, go)
        }
        RoundButton(Icons.Default.Close, R.string.close, go::back, Modifier.safeDrawingPadding().padding(12.dp))
    }
}

@Composable
private fun FeedPage(preview: Preview, active: Boolean, liked: Boolean, vm: ViewerViewModel, go: Navigator) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var player by remember { mutableStateOf<Player?>(null) }
    var paused by remember(active) { mutableStateOf(false) }
    var fast by remember(active) { mutableStateOf(false) }
    var failed by remember(active) { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val likedNow by rememberUpdatedState(liked)
    val details by produceState<Details?>(null, preview.uri) { value = vm.details(preview.uri) }
    val name = details?.run { task?.username ?: file?.username }.orEmpty()
    fun toggle() = player?.run { if (playWhenReady) pause() else play() }
    // Android stops it as well, when another app comes to the front or the headphones are pulled out.
    DisposableEffect(player) {
        val now = player
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
            }
        }
        now?.addListener(listener)
        onDispose { now?.removeListener(listener) }
    }
    LaunchedEffect(player) {
        val now = player ?: return@LaunchedEffect
        while (true) {
            progress = if (now.duration > 0) now.currentPosition.toFloat() / now.duration else 0f
            delay(50)
        }
    }

    Box(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "@$name"; onClick { toggle(); true } }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        if (fast) player?.setPlaybackSpeed(1f)
                        fast = false
                    },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        player?.setPlaybackSpeed(2f)
                        fast = true
                    },
                    onDoubleTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        if (!likedNow) vm.like(preview.uri, true)
                    },
                    onTap = { toggle() },
                )
            },
    ) {
        when {
            failed -> Text(
                stringResource(R.string.viewer_gone), Modifier.align(Alignment.Center).padding(48.dp), Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            )
            active && preview.type == MediaType.VIDEO -> VideoPlayer(preview.uri, vm.client, onChrome = {}, onPlayer = { player = it }, onFail = { failed = true }, controls = false) { Poster(preview) }
            else -> Poster(preview)
        }
        AnimatedVisibility(paused, Modifier.align(Alignment.Center), Motion.iconIn, Motion.iconOut) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(88.dp), Color.White.copy(alpha = 0.85f))
        }
        AnimatedVisibility(fast, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 18.dp), Motion.swapIn, Motion.swapOut) {
            Text(
                stringResource(R.string.feed_fast), Modifier.clip(CircleShape).background(Scrim).padding(horizontal = 16.dp, vertical = 8.dp),
                Color.White, style = MaterialTheme.typography.labelLarge,
            )
        }

        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 16.dp, end = 8.dp, top = 48.dp, bottom = 16.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("@$name", color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val caption = details?.task?.caption
                if (!caption.isNullOrBlank()) Text(caption, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (liked) RoundButton(Icons.Default.Favorite, R.string.liked, { vm.like(preview.uri, false) }, tint = Brand.heart)
                else RoundButton(Icons.Default.FavoriteBorder, R.string.like, { vm.like(preview.uri, true) })
                RoundButton(Icons.Default.Share, R.string.share, { context.shareFile(preview.uri.toUri(), preview.mime ?: "*/*") })
                RoundButton(Icons.Default.MoreHoriz, R.string.more, { go.viewer(listOf(preview), preview.uri) })
            }
        }
        // Read while drawing, so that nothing else is done twenty times a second.
        if (preview.type == MediaType.VIDEO) Spacer(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().fillMaxWidth().height(3.dp).drawBehind {
                drawRect(Color.White.copy(alpha = 0.25f))
                drawRect(Color.White, size = Size(size.width * progress, size.height))
            },
        )
    }
}
