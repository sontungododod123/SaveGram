package com.savegram.app.ui.social

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.savegram.app.R
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.repository.SocialRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.changes.ago
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.viewer.Poster
import com.savegram.app.ui.viewer.RoundButton
import com.savegram.app.ui.viewer.Screen
import com.savegram.app.ui.viewer.newPlayer
import com.savegram.app.ui.viewer.pullToClose
import com.savegram.app.ui.viewer.rememberClock
import com.savegram.app.ui.viewer.start
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@HiltViewModel
class StoryViewModel @Inject constructor(
    state: SavedStateHandle, private val social: SocialRepository, private val pages: PageRepository, private val downloads: DownloadRepository,
    settings: SettingsRepository, val client: OkHttpClient,
) : ViewModel() {
    private val wanted: String = state["username"] ?: ""
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val saved = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Whose stories there are to look at, and which of them was asked for. Null until that is known. */
    val people = MutableStateFlow<Pair<List<Person>, Int>?>(null)

    /** By name: the stories, or why there are none. */
    val stories = mutableStateMapOf<String, Result<List<MediaPost>>>()
    private val asked = mutableSetOf<String>()

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            // In the order of the row they were chosen from. Without it there is still the one that was asked for.
            val row = try { social.tray().sortedBy { !it.hasNews() } } catch (_: AppException) { emptyList() }
            val at = row.indexOfFirst { it.username.equals(wanted, ignoreCase = true) }
            people.value = if (at >= 0) row to at else listOf(Person(wanted, wanted, "", null)) to 0
        }
    }

    fun load(username: String, again: Boolean = false) {
        if (!asked.add(username) && !again) return
        if (again) stories.remove(username)
        viewModelScope.launch {
            stories[username] = try {
                Result.success(social.stories(username).filter { it.items.isNotEmpty() }.also { if (it.isNotEmpty()) pages.visitStories(Platform.INSTAGRAM, username, it) })
            } catch (e: AppException) {
                Result.failure(e)
            }
        }
    }

    fun download(post: MediaPost) {
        viewModelScope.launch { queued.value = downloads.fetch(post, settings.first()) }
    }
}

/** How long a photo stays. */
private const val PHOTO_MS = 5_000

/** Stories, one person after the other, like the sides of a cube. [moving]: the screen itself slides. */
@Composable
fun StoryScreen(go: Navigator, moving: Boolean = false, vm: StoryViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val people by vm.people.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    val player = remember { newPlayer(context, vm.client) }
    DisposableEffect(player) { onDispose { player.release() } }
    var front by remember { mutableStateOf(true) }
    LifecycleResumeEffect(player) {
        front = true
        onPauseOrDispose {
            front = false
            player.pause()
        }
    }
    var alpha by remember { mutableFloatStateOf(1f) }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = alpha) }) {
        val (list, first) = people ?: return@Box CircularProgressIndicator(Modifier.align(Alignment.Center), Color.White)
        val pager = rememberPagerState(first) { list.size }
        fun turn(by: Int) {
            val to = pager.settledPage + by
            if (to in list.indices) scope.launch { pager.animateScrollToPage(to) } else if (by > 0) go.leave("stories")
        }
        HorizontalPager(pager, Modifier.fillMaxSize().pullToClose({ alpha = it }, go::back), beyondViewportPageCount = 1, key = { list[it].id }) { index ->
            val here = index == pager.settledPage
            if (here) LaunchedEffect(Unit) { vm.load(list[index].username) }
            Box(Modifier.fillMaxSize().side(pager, index).background(Color.Black)) {
                Stories(list[index], here && front && !moving && !pager.isScrollInProgress, player, vm, go, ::turn)
            }
        }
    }
}

/** One side of a cube that turns with the finger. */
private fun Modifier.side(pager: PagerState, index: Int) = graphicsLayer {
    val away = (index - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
    transformOrigin = TransformOrigin(if (away > 0) 0f else 1f, 0.5f)
    cameraDistance = 16f * density
    rotationY = 60f * away
    alpha = 1f - 0.5f * abs(away)
}

@Composable
private fun Stories(person: Person, active: Boolean, player: Player, vm: StoryViewModel, go: Navigator, onTurn: (Int) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val gate = rememberDownloadGate()
    val config by vm.settings.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val answer = vm.stories[person.username]
    val stories = answer?.getOrNull().orEmpty()
    // Goes on where somebody has stopped, here or on Instagram.
    var at by rememberSaveable(stories.size) { mutableIntStateOf(maxOf(person.watchedAt, watched[person.username] ?: 0).let { until -> stories.indexOfFirst { it.takenAt > until } }.coerceAtLeast(0)) }
    val story = stories.getOrNull(at)
    val file = remember(story, config) { story?.items?.firstNotNullOfOrNull { it.look(config) } }
    val video = file?.type == MediaType.VIDEO
    var held by remember { mutableStateOf(false) }
    var failed by remember(at) { mutableStateOf(false) }
    val photo = remember(at, stories.size) { Animatable(0f) }
    val clock = rememberClock(player.takeIf { active && video })
    val sink = remember { Sink() }
    fun step(by: Int) {
        val to = at + by
        if (to in stories.indices) at = to else if (by > 0 || at == 0) onTurn(by)
    }
    val onward by rememberUpdatedState { step(1) }

    LaunchedEffect(active, story?.id) { if (active && story != null) watched[person.username] = maxOf(watched[person.username] ?: 0, story.takenAt) }
    LaunchedEffect(active, file?.uri) { if (active && video) player.start(file!!.uri, loop = false) else if (active) player.clearMediaItems() }
    LaunchedEffect(active, held, video) { if (active && video) player.playWhenReady = !held }
    DisposableEffect(active, at, video) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && player.currentMediaItem != null) onward()
            }
        }
        if (active && video) player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val readOut = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(active, held, at, video, file != null) {
        // Without animations the time would be over at once, and whoever has it read out needs longer.
        if (!active || held || video || file == null || readOut || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        photo.animateTo(1f, tween(((1f - photo.value) * PHOTO_MS).toInt(), easing = LinearEasing))
        onward()
    }

    val next = stringResource(R.string.story_next)
    val back = stringResource(R.string.story_back)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().semantics {
                contentDescription = "Story @${person.username}"
                onClick(next) { step(1); true }
                customActions = listOf(CustomAccessibilityAction(back) { step(-1); true })
            }.pointerInput(stories.size) {
                detectTapGestures(
                    onPress = {
                        held = true
                        tryAwaitRelease()
                        held = false
                    },
                    onLongPress = { }, // only looked at longer
                ) { place -> step(if (place.x < size.width / 3) -1 else 1) }
            },
        ) {
            if (file != null) {
                if (video && active && !failed) Screen(player, { failed = true }, Modifier.fillMaxSize()) { Poster(file) } else Poster(file)
            }
            if (answer == null) CircularProgressIndicator(Modifier.align(Alignment.Center), Color.White)
        }
        sink.Drawn()
        (answer?.exceptionOrNull() as? AppException)?.let { e ->
            ErrorView(e.kind, Modifier.align(Alignment.Center), e.retryAt, { vm.load(person.username, again = true) }, { go.login(Platform.INSTAGRAM) })
        }
        if (answer?.isSuccess == true && stories.isEmpty()) Text(stringResource(R.string.stories_none), Modifier.align(Alignment.Center).padding(40.dp), Color.White, style = MaterialTheme.typography.bodyLarge)

        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))).safeDrawingPadding().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (stories.size > 20) 2.dp else 4.dp)) {
                stories.indices.forEach { index ->
                    Spacer(
                        Modifier.weight(1f).height(3.dp).drawBehind {
                            val corner = CornerRadius(size.height / 2)
                            val part = if (index < at) 1f else if (index > at) 0f else if (video) clock.part else photo.value
                            drawRoundRect(Color.White.copy(alpha = 0.35f), cornerRadius = corner)
                            drawRoundRect(Color.White, size = Size(size.width * part, size.height), cornerRadius = corner)
                        },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { go.profile(Platform.INSTAGRAM, person.username) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Avatar(person.avatarUrl, person.username, Modifier.size(40.dp))
                    Column {
                        Text("@${person.username}", color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (story != null && story.takenAt > 0) Text(ago(story.takenAt * 1000), color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
                RoundButton(Icons.Default.Close, R.string.close, go::back)
            }
        }
        if (story != null) RoundButton(
            if (story.savedIn(saved)) Icons.Default.DownloadDone else Icons.Default.Download, if (story.savedIn(saved)) R.string.insta_saved else R.string.download,
            {
                gate {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    sink.start(null)
                    vm.download(story)
                }
            },
            Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(20.dp).size(56.dp),
        )
    }
}
