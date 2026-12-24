package com.savegram.app.ui.social

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PeopleAlt
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import com.savegram.app.domain.plan
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.repository.SocialRepository
import com.savegram.app.domain.start
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.changes.ago
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.QuietButton
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.ring
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.Dots
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.Screen
import com.savegram.app.ui.viewer.newPlayer
import com.savegram.app.ui.viewer.start
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Up to when somebody's stories were looked at in this app, in epoch seconds. Instagram is not told, so it cannot say.
 * shortcut: forgotten when the app ends, keep it in the DataStore if rings that light up again bother somebody.
 */
internal val watched = mutableStateMapOf<String, Long>()
internal fun Person.hasNews() = storyAt > maxOf(watchedAt, watched[username] ?: 0)

/** A look costs less than the original, which is fetched only by the download. */
internal fun MediaItem.look(config: AppSettings): Preview? = pick(Quality.HD720, watermark = false)?.url?.let {
    val small = thumbnailUrl ?: it
    Preview(it, type, small, if (type == MediaType.IMAGE) it else posterUrl ?: small, request = DownloadRequest(this, pick(config.quality, config.watermark)))
}

/** Queues what of [post] is not on the phone, and returns the number of files. */
internal suspend fun DownloadRepository.fetch(post: MediaPost, config: AppSettings): Int = plan(listOf(post), config).let { start(it, again = it.requests.isEmpty()) }

@HiltViewModel
class InstagramViewModel @Inject constructor(
    private val social: SocialRepository, private val downloads: DownloadRepository, settings: SettingsRepository, val client: OkHttpClient,
) : ViewModel() {
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val saved = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Null until it is known who has a story. */
    val tray = MutableStateFlow<List<Person>?>(null)
    val posts = MutableStateFlow(emptyList<MediaPost>())
    val loading = MutableStateFlow(false)
    val problem = MutableStateFlow<AppException?>(null)

    /** Instagram has nothing more to show. */
    val end = MutableStateFlow(false)

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)
    private var job: Job? = null

    init { load() }

    fun load() = look {
        end.value = false
        tray.value = try {
            social.tray(fresh = tray.value != null)
        } catch (e: AppException) {
            // Without the stories the posts may still be there.
            if (e.kind != ErrorKind.PARSE) throw e
            emptyList()
        }
        posts.value = social.feed(more = false).posts
        end.value = posts.value.isEmpty()
    }

    fun more() {
        if (end.value || problem.value != null || job?.isActive == true) return
        look {
            // Another page was opened in between, and this one begins at the top again.
            repeat(TRIES) {
                val page = social.feed(more = true)
                val known = posts.value.mapTo(HashSet()) { it.id }
                val new = page.posts.filter { it.id !in known }
                posts.value += new
                if (new.isNotEmpty()) return@look
                if (page.nextCursor == null) return@repeat
            }
            end.value = true
        }
    }

    /** After something went wrong. */
    fun again() = if (posts.value.isEmpty()) load() else {
        problem.value = null
        more()
    }

    private fun look(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        problem.value = null
        loading.value = true
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: AppException) {
                problem.value = e
            } finally {
                loading.value = false
            }
        }
    }

    fun download(post: MediaPost) {
        viewModelScope.launch { queued.value = downloads.fetch(post, settings.first()) }
    }

    private companion object {
        const val TRIES = 4
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstagramScreen(go: Navigator, vm: InstagramViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val gate = rememberDownloadGate()
    val tray by vm.tray.collectAsStateWithLifecycle()
    val posts by vm.posts.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val end by vm.end.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val config by vm.settings.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    LaunchedEffect(Unit) {
        // Back from the login.
        if (go.loggedIn == Platform.INSTAGRAM) {
            go.loggedIn = null
            vm.again()
        }
    }
    val list = rememberLazyListState()
    val entrance = rememberEntrance()
    val near by remember { derivedStateOf { list.layoutInfo.run { totalItemsCount > 0 && (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 4 } } }
    LaunchedEffect(near, posts.size) { if (near && posts.isNotEmpty()) vm.more() }

    // Videos play by themselves, without sound, where that costs nothing. One player for all of them.
    val free = remember { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false }
    val player = remember { if (free) newPlayer(context, vm.client).apply { volume = 0f; setAudioAttributes(AudioAttributes.DEFAULT, false) } else null }
    DisposableEffect(player) { onDispose { player?.release() } }
    if (player != null) LifecycleResumeEffect(player) {
        player.play()
        onPauseOrDispose { player.pause() }
    }
    /** The post in the middle. While the list moves, it stays the one that was there before. */
    var middle by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(list) {
        snapshotFlow {
            if (list.isScrollInProgress) null
            else list.layoutInfo.run { visibleItemsInfo.filter { it.contentType == POST }.minByOrNull { abs(it.offset + it.size / 2 - viewportEndOffset / 2) } }?.key
        }.filterNotNull().collect { middle = it }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(stringResource(R.string.insta), style = MaterialTheme.typography.titleLarge) }, navigationIcon = { BackButton(go::back) },
                actions = { IconButton({ go.people(false) }) { Icon(Icons.Default.PeopleAlt, stringResource(R.string.stat_following)) } },
            )
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::load, modifier = Modifier.padding(padding).fillMaxSize(), enabled = !loading) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                item("tray") { Tray(tray, loading, go) }
                if (posts.isNotEmpty()) item("hint") {
                    Text(stringResource(R.string.insta_double), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                itemsIndexed(posts, key = { _, post -> post.id }, contentType = { _, _ -> POST }) { index, post ->
                    PostCard(
                        post, config, post.savedIn(saved), player.takeIf { middle == post.id }, go, Modifier.widthIn(max = 560.dp).arriving(entrance, index),
                    ) { gate { vm.download(post) } }
                }
                if (posts.isEmpty() && loading) items(2) { Waiting() }
                problem?.let { e ->
                    item("problem") { ErrorView(e.kind, retryAt = e.retryAt, onRetry = vm::again, onLogin = { go.login(Platform.INSTAGRAM) }) }
                }
                if (posts.isNotEmpty() && loading) item("more") { Waiting() }
                if (end && !loading) item("end") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(36.dp), MaterialTheme.colorScheme.outline)
                        Text(stringResource(R.string.insta_end), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        TextButton(vm::load) { Text(stringResource(R.string.insta_reload)) }
                    }
                }
            }
        }
    }
}

private const val POST = "post"

/** Those with a story. The ones with something new come first and have a coloured ring. */
@Composable
private fun Tray(people: List<Person>?, loading: Boolean, go: Navigator) {
    val dark = MaterialTheme.colorScheme.isDark
    if (people != null && people.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
        if (people == null) {
            if (loading) items(6) { Box(Modifier.padding(horizontal = 6.dp).size(76.dp).skeleton(CircleShape)) }
        } else items(people.sortedBy { !it.hasNews() }, key = { it.id }) { person ->
            Column(
                Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).pressable { go.stories(person.username) }.width(88.dp).padding(horizontal = 6.dp, vertical = 4.dp)
                    .clearAndSetSemantics { contentDescription = "Story @${person.username}"; onClick { go.stories(person.username); true } },
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                Avatar(
                    person.avatarUrl, person.username,
                    Modifier.size(76.dp).ring(Brand.field(Platform.INSTAGRAM, dark), MaterialTheme.colorScheme.outlineVariant, person.hasNews()).padding(6.dp),
                )
                Text(person.username, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Waiting() = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).skeleton(CircleShape))
        Box(Modifier.size(140.dp, 16.dp).skeleton())
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).skeleton())
}

/** [player] is set while this post is in the middle of the screen. */
@Composable
private fun PostCard(post: MediaPost, config: AppSettings, saved: Boolean, player: Player?, go: Navigator, modifier: Modifier, onDownload: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val files = remember(post, config.quality, config.watermark) { post.items.mapNotNull { it.look(config) } }
    if (files.isEmpty()) return
    val pager = rememberPagerState { files.size }
    val at = pager.settledPage.coerceAtMost(files.lastIndex)
    // As Instagram shows them itself: all pictures of a post in the shape of the first.
    val shape = remember(post) { post.items[0].variants.firstOrNull()?.takeIf { it.width > 0 && it.height > 0 }?.run { width.toFloat() / height } ?: 0.8f }.coerceIn(0.7f, 1.91f)
    val sink = remember { Sink() }
    val fetch by rememberUpdatedState {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onDownload()
    }
    val playing = player?.takeIf { files[at].type == MediaType.VIDEO }
    var failed by remember(post) { mutableStateOf(false) }
    LaunchedEffect(playing, at) { if (playing != null) playing.start(files[at].uri, loop = true) else player?.clearMediaItems() }

    Column(modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { go.profile(Platform.INSTAGRAM, post.username) }.padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 40.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Avatar(post.avatarUrl, post.username, Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text("@${post.username}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (post.takenAt > 0) Text(ago(post.takenAt * 1000), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { files[it].uri }, userScrollEnabled = files.size > 1) { index ->
                val file = files[index]
                Box(
                    Modifier.fillMaxSize().sharedMedia(file.uri).pointerInput(files) {
                        detectTapGestures(onDoubleTap = { sink.start(it); fetch() }, onTap = { go.viewer(files, file.uri) })
                    }.semantics { contentDescription = "@${post.username}"; onClick { go.viewer(files, file.uri); true } },
                ) {
                    if (playing != null && index == at && !failed) Screen(playing, { failed = true }, Modifier.fillMaxSize()) { MediaThumb(file.poster, file.type, Modifier.fillMaxSize(), badged = false) }
                    else MediaThumb(file.poster, file.type, Modifier.fillMaxSize())
                }
            }
            sink.Drawn()
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { if (files.size > 1) Dots(files.size, at, color = MaterialTheme.colorScheme.onSurface) }
            AnimatedContent(saved, transitionSpec = { Motion.iconIn togetherWith Motion.iconOut }, label = "saved") { done ->
                if (done) Row(Modifier.heightIn(min = 44.dp).padding(end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    val color = Brand.successColor(MaterialTheme.colorScheme.isDark)
                    Icon(Icons.Default.DownloadDone, null, Modifier.size(20.dp), color)
                    Text(stringResource(R.string.insta_saved), color = color, style = MaterialTheme.typography.titleSmall)
                } else QuietButton(stringResource(R.string.download), Icons.Default.Download, { sink.start(null); fetch() })
            }
        }
        if (post.caption.isNotBlank()) {
            var open by remember(post.id) { mutableStateOf(false) }
            Text(
                post.caption, Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The arrow of the app's mark, falling into its tray over a picture that is being downloaded. */
internal class Sink {
    private val clock = Animatable(1f)
    private var place by mutableStateOf<Offset?>(null)
    private var round by mutableIntStateOf(0)

    /** Without a place it is in the middle. */
    fun start(at: Offset?) {
        place = at
        round++
    }

    @Composable
    fun Drawn() {
        LaunchedEffect(round) {
            if (round == 0) return@LaunchedEffect
            clock.snapTo(0f)
            clock.animateTo(1f, Motion.burst)
        }
        if (round == 0) return
        Box(Modifier.fillMaxSize(), if (place == null) Alignment.Center else Alignment.TopStart) {
            Icon(
                Icons.Default.Download, null,
                Modifier.offset { place?.let { IntOffset((it.x - 52.dp.toPx()).roundToInt(), (it.y - 52.dp.toPx()).roundToInt()) } ?: IntOffset.Zero }.size(104.dp).graphicsLayer {
                    val now = clock.value
                    // Quickly there, a little too large, then down and gone.
                    val grown = if (now < 0.25f) now / 0.25f * 1.2f else if (now < 0.4f) 1.2f - (now - 0.25f) / 0.15f * 0.2f else 1f
                    scaleX = grown
                    scaleY = grown
                    alpha = if (now >= 1f) 0f else 1f - ((now - 0.6f) / 0.4f).coerceIn(0f, 1f)
                    translationY = 70.dp.toPx() * ((now - 0.55f) / 0.45f).coerceIn(0f, 1f)
                }.background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(20.dp),
                Color.White,
            )
        }
    }
}
