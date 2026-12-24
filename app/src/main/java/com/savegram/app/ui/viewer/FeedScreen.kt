package com.savegram.app.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Origin
import com.savegram.app.domain.model.Platform
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.theme.Brand
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What was published together: its pictures and videos in their order, and the [sound] that was saved with them. */
class FeedPost(val files: List<Preview>, val sound: String?) {
    val key get() = files[0].uri
}

/** Puts the files of a post together again, where the first of them is. What nothing is known about stands for itself. */
internal fun posts(files: List<Preview>, origins: Map<String, Origin>): List<FeedPost> {
    val sounds = HashMap<Pair<Platform, String>, String>()
    origins.values.forEach { if (it.type == MediaType.AUDIO) sounds[it.platform to it.postId] = it.outputUri }
    return files.groupBy { file -> origins[file.uri]?.let { it.platform to it.postId } ?: file.uri }.values.map { group ->
        FeedPost(group.sortedBy { origins[it.uri]?.itemIndex ?: 0 }, origins[group[0].uri]?.let { sounds[it.platform to it.postId] })
    }
}

/** How long a picture stays when the feed goes on by itself. */
private const val PICTURE_MS = 3_500

/**
 * The saved posts one below the other, as in the apps they come from; the files of one are beside each other. A swipe leads on. [moving]: the screen
 * itself slides.
 */
@Composable
fun FeedScreen(previews: List<Preview>, go: Navigator, moving: Boolean = false, vm: ViewerViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val origins by vm.origins.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadOrigins() }
    // The last one was deleted in the viewer.
    LaunchedEffect(previews.isEmpty()) { if (previews.isEmpty()) go.leave("feed") }
    /** Where the shuffled order comes from; 0 leaves everything as it is. */
    var shuffle by rememberSaveable { mutableStateOf(0) }
    var bare by rememberSaveable { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }

    // One for all. Making a new one for every video takes long enough to be felt, and so does taking the old one apart.
    val player = remember { newPlayer(context, vm.client) }
    DisposableEffect(player) { onDispose { player.release() } }
    // Goes on where it stopped, unless somebody had stopped it.
    var waiting by remember { mutableStateOf(false) }
    LifecycleResumeEffect(player) {
        if (waiting) player.play()
        waiting = false
        onPauseOrDispose {
            waiting = player.playWhenReady
            player.pause()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val known = origins
        if (known != null && previews.isNotEmpty()) {
            val posts = remember(previews.toList(), known, shuffle) { posts(previews, known).let { if (shuffle == 0) it else it.shuffled(Random(shuffle)) } }
            val pager = rememberPagerState { posts.size }
            var order by rememberSaveable { mutableStateOf(shuffle) }
            LaunchedEffect(shuffle) {
                if (order != shuffle) pager.scrollToPage(0)
                order = shuffle
            }
            VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { posts[it].key }) { index ->
                FeedPage(posts[index], index == pager.settledPage && !moving, player, favourites, auto, bare, vm, go, { bare = false }) {
                    if (index + 1 < posts.size) scope.launch { pager.animateScrollToPage(index + 1) }
                }
            }
        }
        AnimatedVisibility(!bare, enter = Motion.swapIn, exit = Motion.swapOut) {
            Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp)) {
                RoundButton(Icons.Default.Close, R.string.close, go::back)
                Spacer(Modifier.weight(1f))
                Box {
                    RoundButton(Icons.Default.Tune, R.string.feed_options, { options = true })
                    DropdownMenu(options, { options = false }) {
                        Option(R.string.feed_auto, auto) { vm.setAuto(!auto) }
                        Option(R.string.feed_shuffle, shuffle != 0) { shuffle = if (shuffle == 0) Random.nextInt(1, Int.MAX_VALUE) else 0 }
                        Option(R.string.feed_hide, bare) { bare = !bare; options = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun Option(label: Int, on: Boolean, onClick: () -> Unit) = DropdownMenuItem({ Text(stringResource(label)) }, onClick, trailingIcon = { Checkbox(on, null) })

@Composable
private fun FeedPage(
    post: FeedPost, active: Boolean, player: Player, favourites: Set<String>, auto: Boolean, bare: Boolean, vm: ViewerViewModel, go: Navigator, onShow: () -> Unit, onNext: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { post.files.size }
    val at = pager.settledPage.coerceAtMost(post.files.lastIndex)
    val file = post.files[at]
    val video = file.type == MediaType.VIDEO
    val clock = rememberClock(player.takeIf { active })
    var fast by remember(active) { mutableStateOf(false) }
    var failed by remember(active, file.uri) { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    // Pictures go on by themselves until somebody takes over.
    var stopped by remember(active) { mutableStateOf(false) }
    val heart = remember { Heart() }
    val liked by rememberUpdatedState(file.uri in favourites)
    val details by produceState<Details?>(null, post.key) { value = vm.details(post.key) }
    val name = details?.run { task?.username ?: this.file?.username }.orEmpty()
    val onward by rememberUpdatedState(onNext)

    // A photo post keeps its sound from picture to picture.
    val played = if (video) file.uri else post.sound
    LaunchedEffect(active, played) {
        if (!active) return@LaunchedEffect
        if (played != null) player.start(played, loop = !video || !auto) else player.clearMediaItems()
    }
    LaunchedEffect(auto, video, active) { if (active && video) player.repeatMode = if (auto) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE }
    fun next() {
        if (at < post.files.lastIndex) scope.launch { pager.animateScrollToPage(at + 1) } else if (auto) onward()
    }
    DisposableEffect(active, at, auto) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && video && auto) next()
            }
        }
        if (active) player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(pager) { pager.interactionSource.interactions.collect { stopped = true } }
    val silent = post.sound == null
    LaunchedEffect(active, at, video, stopped, clock.playing, auto) {
        if (!active || video || stopped || (!clock.playing && !silent) || (post.files.size == 1 && !auto)) return@LaunchedEffect
        delay(PICTURE_MS.toLong())
        next()
    }
    fun toggle() {
        if (bare) return onShow()
        if (video || post.sound != null) player.run { if (playWhenReady) pause() else play() } else stopped = !stopped
    }

    Box(Modifier.fillMaxSize().semantics { contentDescription = "@$name"; onClick { toggle(); true } }) {
        Glow(file)
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { post.files[it].uri }, userScrollEnabled = post.files.size > 1) { index ->
            val shown = post.files[index]
            Box(
                Modifier.fillMaxSize().watch(player.takeIf { active && video }, { fast = it }, { place, _ ->
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    heart.show(place)
                    if (!liked) vm.like(file.uri, true)
                }) { toggle() },
            ) {
                when {
                    failed && index == at -> Text(
                        stringResource(R.string.viewer_gone), Modifier.align(Alignment.Center).padding(48.dp), Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                    )
                    active && index == at && shown.type == MediaType.VIDEO -> Screen(player, { failed = true }, Modifier.fillMaxSize()) { Poster(shown) }
                    shown.type == MediaType.VIDEO -> Poster(shown)
                    else -> Drifting(shown, active && index == at)
                }
            }
        }
        heart.Drawn()
        AnimatedVisibility(active && !held && (if (video || !silent) !clock.playing else stopped && post.files.size > 1), Modifier.align(Alignment.Center), Motion.iconIn, Motion.iconOut) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(88.dp), Color.White.copy(alpha = 0.85f))
        }
        AnimatedVisibility(fast, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 18.dp), Motion.swapIn, Motion.swapOut) { Note(stringResource(R.string.feed_fast)) }
        AnimatedVisibility(!bare && !held && !fast, Modifier.align(Alignment.BottomStart), Motion.swapIn, Motion.swapOut) {
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)))).windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 48.dp, bottom = if (video) 26.dp else 16.dp),
            ) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
                    Words(name, details?.task?.caption.orEmpty(), Modifier.weight(1f))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (liked) RoundButton(Icons.Default.Favorite, R.string.liked, { vm.like(file.uri, false) }, tint = Brand.heart)
                        else RoundButton(Icons.Default.FavoriteBorder, R.string.like, { vm.like(file.uri, true) })
                        RoundButton(Icons.Default.Share, R.string.repost, { scope.launch { vm.repost(context, post.files) } })
                        RoundButton(Icons.Default.MoreHoriz, R.string.more, { go.viewer(post.files, file.uri) })
                    }
                }
                if (post.files.size > 1) Dots(post.files.size, at, Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp))
            }
        }
        if (video && active && !bare) SeekBar(clock, player, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 12.dp)) { held = it }
    }
}

/** Whose post it is and what was written. A tap unfolds long texts. */
@Composable
private fun Words(name: String, caption: String, modifier: Modifier) {
    var open by remember(caption) { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("@$name", color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption.isNotBlank()) Text(
            caption,
            Modifier.animateContentSize(Motion.sizeGentle).clickable { open = !open }.then(if (open) Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()) else Modifier),
            Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Which of [count] files is shown. Many of them are only counted. */
@Composable
internal fun Dots(count: Int, at: Int, modifier: Modifier = Modifier, color: Color = Color.White) = Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (count <= 12) repeat(count) { Box(Modifier.size(if (it == at) 8.dp else 6.dp).background(color.copy(alpha = if (it == at) 1f else 0.45f), CircleShape)) }
    Text(stringResource(R.string.feed_place, at + 1, count), Modifier.padding(start = 6.dp), color, style = MaterialTheme.typography.labelMedium)
}

/** A picture that comes slowly nearer while it is looked at. */
@Composable
private fun Drifting(file: Preview, active: Boolean) {
    val near = remember { Animatable(0f) }
    LaunchedEffect(active) {
        near.snapTo(0f)
        if (active) near.animateTo(1f, tween(PICTURE_MS * 2, easing = LinearEasing))
    }
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1f + 0.06f * near.value; scaleY = scaleX }) { Poster(file) }
}

/** The colours of a picture that does not fill the screen, as if it threw light on what is around it. */
@Composable
private fun Glow(file: Preview) {
    val context = LocalContext.current
    // So small that enlarging it leaves nothing but its colours.
    AsyncImage(
        remember(file) { ImageRequest.Builder(context).data(file.poster).size(24).memoryCacheKey("glow:${file.poster}").build() },
        null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f; scaleX = 1.2f; scaleY = 1.2f }, contentScale = ContentScale.Crop,
    )
}

/** Jumps up where somebody has tapped twice. */
private class Heart {
    private val clock = Animatable(1f)
    private var place by mutableStateOf(Offset.Zero)
    private var round by mutableStateOf(0)

    fun show(at: Offset) {
        place = at
        round++
    }

    @Composable
    fun Drawn() {
        LaunchedEffect(round) {
            if (round == 0) return@LaunchedEffect
            clock.snapTo(0f)
            clock.animateTo(1f, tween(620, easing = LinearEasing))
        }
        if (round == 0) return
        Icon(
            Icons.Default.Favorite, null,
            Modifier.offset { IntOffset((place.x - 56.dp.toPx()).roundToInt(), (place.y - 72.dp.toPx()).roundToInt()) }.size(112.dp).graphicsLayer {
                val now = clock.value
                // Quickly there, a little too large, and then up and away.
                val grown = if (now < 0.25f) now / 0.25f * 1.25f else if (now < 0.4f) 1.25f - (now - 0.25f) / 0.15f * 0.25f else 1f
                scaleX = grown
                scaleY = grown
                rotationZ = if (round % 2 == 0) 12f else -12f
                alpha = if (now >= 1f) 0f else 1f - ((now - 0.6f) / 0.4f).coerceIn(0f, 1f)
                translationY = -60.dp.toPx() * ((now - 0.6f) / 0.4f).coerceIn(0f, 1f)
            },
            Brand.heart,
        )
    }
}
