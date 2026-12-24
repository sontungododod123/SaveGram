package com.savegram.app.ui

import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.savegram.app.R
import com.savegram.app.domain.Period
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.changes.ChangesScreen
import com.savegram.app.ui.common.BarSymbols
import com.savegram.app.ui.common.ClipReader
import com.savegram.app.ui.common.Flood
import com.savegram.app.ui.common.FloodLayer
import com.savegram.app.ui.common.LocalCurtain
import com.savegram.app.ui.common.LocalFlood
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.SharedMedia
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.history.HistoryScreen
import com.savegram.app.ui.home.HomeScreen
import com.savegram.app.ui.library.CleanScreen
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.library.RecapScreen
import com.savegram.app.ui.library.TrashScreen
import com.savegram.app.ui.login.LoginScreen
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.result.ResultScreen
import com.savegram.app.ui.settings.SettingsScreen
import com.savegram.app.ui.social.InstagramScreen
import com.savegram.app.ui.social.PeopleScreen
import com.savegram.app.ui.social.StoryScreen
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.CutScreen
import com.savegram.app.ui.viewer.FeedScreen
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Every place that opens another screen, so route strings live in this file only. */
class Navigator(private val nav: NavController) {
    /** Id of the screen that [back] has uncovered last. */
    private var uncovered: String? = null

    /** The screen that was opened last, by its id, and what it was opened for. */
    private var opened: Pair<String?, String>? = null

    /** For a button. */
    fun back() {
        val now = nav.currentBackStackEntry ?: return
        // The screen that slides out can still be tapped, and the one it uncovers must not leave along with it.
        if (now.id != uncovered || now.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) pop()
    }

    /** The [screen], the start of its address, is done by itself. Nothing happens when the person has left it already and it only still slides out. */
    fun leave(screen: String) {
        if (nav.currentDestination?.route?.startsWith(screen) == true) pop()
    }

    private fun pop() {
        if (nav.previousBackStackEntry == null) return // nothing but an empty window would be left
        nav.popBackStack()
        uncovered = nav.currentBackStackEntry?.id
    }

    /** A second tap while the screen comes in must neither open it twice nor look everything up twice. */
    private inline fun once(what: String, navigate: () -> Unit) {
        if (opened == nav.currentBackStackEntry?.id to what) return
        navigate()
        opened = nav.currentBackStackEntry?.id to what
    }

    /** What was found for these [links]. A single page needs no analysing, so the screen in between is skipped. */
    fun open(links: List<String>) {
        val only = links.singleOrNull()?.let(LinkParser::parse)
        if (only is LinkTarget.Profile) profile(only.platform, only.username) else result(links.joinToString("\n"))
    }

    fun result(input: String, shared: Boolean = false) =
        once("result $input") { nav.navigate("result?input=${Uri.encode(input)}&shared=$shared") }

    fun profile(platform: Platform, username: String, replace: Boolean = false) = once("profile $platform $username") {
        nav.navigate("profile/$platform/${Uri.encode(username)}") {
            if (replace) popUpTo(RESULT) { inclusive = true }
        }
    }

    /** Set after a login. The screen that had asked for it takes it back and tries again. */
    var loggedIn: Platform? = null

    fun login(platform: Platform) = once("login $platform") { nav.navigate("login/$platform") }

    fun settings() = nav.open(Tab.SETTINGS)

    /** The list itself, also when one of its files is open on top of it. */
    fun library() {
        if (!nav.popBackStack(Tab.LIBRARY.route, inclusive = false)) nav.open(Tab.LIBRARY)
    }

    fun home() {
        nav.popBackStack(Tab.HOME.route, inclusive = false)
    }

    private fun keep(list: List<Preview>): String {
        if (lists.size == MAX_LISTS) lists.remove(lists.keys.first())
        return UUID.randomUUID().toString().also { lists[it] = list.toMutableStateList() }
    }

    /** Opens the viewer at [uri]; the other [list] entries are a swipe away. */
    fun viewer(list: List<Preview>, uri: String) = once("viewer $uri") {
        val first = list.find { it.uri == uri } ?: return
        nav.navigate("viewer?uri=${Uri.encode(uri)}&type=${first.type}&thumbnail=${Uri.encode(first.thumbnail)}&list=${keep(list.distinctBy { it.uri })}")
    }

    /** Shows the photos and videos of [list] one below the other. */
    fun feed(list: List<Preview>) = once("feed") {
        val files = list.filter { it.type != MediaType.AUDIO }.distinctBy { it.uri }.ifEmpty { return }
        nav.navigate("feed?uri=${Uri.encode(files[0].uri)}&type=${files[0].type}&list=${keep(files)}")
    }

    fun cut(uri: String) = once("cut $uri") { nav.navigate("cut?uri=${Uri.encode(uri)}") }
    fun changes() = once("changes") { nav.navigate("changes") }
    fun instagram() = once("instagram") { nav.navigate("instagram") }

    /** The stories of [username] on Instagram; those of the others are a swipe away. */
    fun stories(username: String) = once("stories $username") { nav.navigate("stories/${Uri.encode(username)}") }
    fun people(followers: Boolean) = once("people $followers") { nav.navigate("people/$followers") }
    fun trash() = once("trash") { nav.navigate("trash") }
    fun clean() = once("clean") { nav.navigate("clean") }
    fun recap(period: Period) = once("recap") { nav.navigate("recap?from=${period.from.toEpochDay()}&year=${period.year}") }

    /**
     * What was handed to [viewer] or [feed], without what was deleted since. Once Android has ended the app in between, only a [first] one that is saved is
     * left; what had only been looked at has to be looked up again on the screen below.
     */
    fun files(list: String?, first: Preview): SnapshotStateList<Preview> = lists[list] ?: listOf(first).filter { !it.uri.startsWith("http") }.toMutableStateList()

    /** The file at [uri] was deleted. The viewer that has just [shown] it keeps its last one until it has closed. */
    fun gone(uri: String, shown: List<Preview>) = lists.values.forEach { list -> if (list !== shown || list.size > 1) list.removeAll { it.uri == uri } }

    private companion object {
        const val MAX_LISTS = 6

        /**
         * The files of the viewers that are open, as there is no room for them in an address. One can lead to another, so the one that
         * was not looked at for the longest time goes first. Android may make the activity anew in between, and they have to outlive that.
         */
        val lists = LinkedHashMap<String, SnapshotStateList<Preview>>(8, 0.75f, true)
    }
}

private fun NavController.open(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

private const val PROFILE = "profile/{platform}/{username}"
private const val RESULT = "result?input={input}&shared={shared}"
private const val VIEWER = "viewer?uri={uri}&type={type}&thumbnail={thumbnail}&list={list}"
private const val CUT = "cut?uri={uri}"
private const val FEED = "feed?uri={uri}&type={type}&list={list}"
private const val STORIES = "stories/{username}"
private const val RECAP = "recap?from={from}&year={year}"

private val NavBackStackEntry.route get() = destination.route
private fun tabIndex(route: String?) = Tab.entries.indexOfFirst { it.route == route }

/** Between tabs the order in the bar decides where the new screen comes from, elsewhere [otherwise]. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.direction(otherwise: Int): Int {
    val from = tabIndex(initialState.route)
    val to = tabIndex(targetState.route)
    return if (from >= 0 && to >= 0) (if (to > from) 1 else -1) else otherwise
}

/** While its screen slides, a video is left out: it lies in a window of its own, which would stand still or flash black. */
private val AnimatedContentScope.moving: Boolean get() = transition.run { currentState != targetState }

/** A screen whose thumbnails can grow into the viewer, or the viewer itself, which then tells the screen it was opened from. */
private fun NavGraphBuilder.mediaScreen(
    route: String,
    shared: SharedTransitionScope,
    arguments: List<NamedNavArgument> = emptyList(),
    origin: () -> String = { route },
    content: @Composable (NavBackStackEntry) -> Unit,
) = composable(route, arguments) { entry ->
    val media = remember(this) { SharedMedia(shared, this, origin()) }
    CompositionLocalProvider(LocalSharedMedia provides media) { content(entry) }
}

/** These are black all over. */
private val BLACK = setOf(VIEWER, CUT, FEED, RECAP, STORIES)

/** These have a coloured or black block under the clock. */
private val DARK_TOP = BLACK + setOf(Tab.HOME.route, PROFILE)

/** How many files are still to come, for the badge on the first tab. */
@HiltViewModel
class BarViewModel @Inject constructor(private val downloads: DownloadRepository) : ViewModel() {
    val left = downloads.left().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val queue = downloads.queue

    /** The files that were deleted a moment ago and can come back. */
    val thrown = downloads.thrown
    fun settle() = downloads.settle()

    /** Whether everything is back; the screen says so and sets it to null. */
    val restored = MutableStateFlow<Boolean?>(null)
    fun undo() {
        viewModelScope.launch { restored.value = downloads.restore(downloads.thrown.value).isEmpty() }
    }

    suspend fun savedToday() = downloads.savedSince(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
}

/** Going back from the home screen, where nothing else is left to go back to, puts the app into its tray. */
@Composable
private fun WayOut(enabled: Boolean, vm: BarViewModel) {
    val curtain = LocalCurtain.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resources = LocalResources.current
    // The handler ends together with the gesture. What follows takes longer.
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled) { gesture ->
        if (!curtain.leaving) scope.launch {
            val left = vm.left.value
            val today = vm.savedToday()
            curtain.words = if (left > 0) resources.getQuantityString(R.plurals.bye_left, left, left) else if (today > 0) resources.getQuantityString(R.plurals.bye_today, today, today) else ""
        }
        try {
            gesture.collect { if (!curtain.leaving) curtain.pull(it.progress, it.swipeEdge == BackEventCompat.EDGE_LEFT) }
        } catch (e: CancellationException) {
            scope.launch { curtain.release() }
            throw e
        }
        if (curtain.leaving) return@PredictiveBackHandler curtain.hurry()
        scope.launch {
            curtain.leave()
            activity?.moveTaskToBack(true)
            // Next to another app the window may stay where it is.
            delay(1_000)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) curtain.enter()
        }
    }
}

/** Says what was deleted and takes it back, until the ring has run out. */
@Composable
private fun UndoPill(vm: BarViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val thrown by vm.thrown.collectAsStateWithLifecycle()
    val restored by vm.restored.collectAsStateWithLifecycle()
    LaunchedEffect(restored) {
        context.toast(if (restored ?: return@LaunchedEffect) R.string.restored else R.string.restore_refused)
        vm.restored.value = null
    }
    // While it leaves, it still says how many there were.
    var count by remember { mutableIntStateOf(0) }
    if (thrown.isNotEmpty()) count = thrown.size
    val left = remember { Animatable(1f) }
    LaunchedEffect(thrown) {
        if (thrown.isEmpty()) return@LaunchedEffect
        left.snapTo(1f)
        // Not a clock of the animations: somebody who has turned those off still needs the time.
        val steps = 60
        repeat(steps) {
            delay(UNDO_MS / steps)
            left.animateTo(1f - (it + 1f) / steps, Motion.tick)
        }
        vm.settle()
    }
    AnimatedVisibility(thrown.isNotEmpty(), modifier, enter = Motion.barIn, exit = Motion.barOut) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 8.dp) {
            Row(Modifier.padding(start = 16.dp, end = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                val ring = MaterialTheme.colorScheme.inversePrimary
                Canvas(Modifier.size(20.dp)) {
                    val line = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(ring.copy(alpha = 0.3f), 0f, 360f, false, style = line)
                    drawArc(ring, -90f, 360f * left.value, false, style = line)
                }
                Text(pluralStringResource(R.plurals.thrown, count, count), Modifier.padding(start = 14.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                TextButton(vm::undo) { Text(stringResource(R.string.undo), color = ring, style = MaterialTheme.typography.titleSmall) }
            }
        }
    }
}

private const val UNDO_MS = 6_000L

/** What a notification leads to. */
sealed interface Goal {
    class Files(val files: List<Preview>) : Goal
    data object Library : Goal

    /** What is not saved yet, and why. */
    data object Queue : Goal

    /** What is different on the pinned pages. */
    data object Changes : Goal
}

/** [paste] is set to download what was copied, by a button outside the app, and [goal] by a notification. [covered]: something else lies on top. */
@Composable
fun AppNavigation(shared: MutableStateFlow<String?>, paste: MutableStateFlow<Boolean>, goal: MutableStateFlow<Goal?>, covered: Boolean = false) {
    val nav = rememberNavController()
    val go = remember(nav) { Navigator(nav) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.isDark
    val bar = hiltViewModel<BarViewModel>()
    val left by bar.left.collectAsStateWithLifecycle()
    val curtain = LocalCurtain.current

    val incoming by shared.collectAsStateWithLifecycle()
    // Right after the start there is nothing to navigate in yet.
    LaunchedEffect(incoming, entry == null) {
        if (entry != null) incoming?.let {
            shared.value = null
            go.result(it, shared = true)
        }
    }

    val opening by goal.collectAsStateWithLifecycle()
    LaunchedEffect(opening, entry == null) {
        val to = opening
        if (entry == null || to == null) return@LaunchedEffect
        goal.value = null
        when (to) {
            is Goal.Files -> go.viewer(to.files, to.files[0].uri)
            Goal.Library -> go.library()
            Goal.Queue -> go.home()
            Goal.Changes -> go.changes()
        }
    }

    val pasting by paste.collectAsStateWithLifecycle()
    val focused = LocalWindowInfo.current.isWindowFocused
    val context = LocalContext.current
    // Only the app in front may read the clipboard, and it is in front once its window has focus.
    LaunchedEffect(pasting, focused, entry == null) {
        if (!pasting || !focused || entry == null) return@LaunchedEffect
        paste.value = false
        val links = ClipReader.links(context)
        if (links.isEmpty()) context.toast(R.string.paste_none) else go.result(links.joinToString("\n"), shared = true)
    }

    BarSymbols(top = !dark && !curtain.covering && (covered || route !in DARK_TOP), bottom = !dark && !curtain.covering && (covered || route !in BLACK))
    // Before the screens, so that whatever is open in them closes first.
    WayOut(curtain.wanted && !covered && route == Tab.HOME.route, bar)

    // Held sideways a phone has no height to give away, so the bar stands at the side.
    val upright = LocalConfiguration.current.screenHeightDp < 480
    val flights = remember { Flights() }
    val flood = remember { Flood() }
    val hidden = LocalDockHidden.current
    val tab = Tab.entries.find { it.route == route }
    val queue by bar.queue.collectAsStateWithLifecycle()
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    fun fetch() {
        val links = ClipReader.links(context)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (links.isEmpty()) context.toast(R.string.fetch_none) else go.open(links)
    }

    Box(Modifier.fillMaxSize()) {
        // Opaque, because the back gesture shrinks the screen on top of the one below. Only the tabs know about the dock: if everything made room for it,
        // the whole screen would jump once it has slid away.
        val tabs: @Composable (@Composable () -> Unit) -> Unit = { content ->
            CompositionLocalProvider(LocalDockRoom provides if (upright) below else DockRoom + below) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(start = if (upright) 88.dp else 0.dp)) { content() }
            }
        }
        SharedTransitionLayout {
            NavHost(
                nav, startDestination = Tab.HOME.route,
                enterTransition = { if (targetState.route == VIEWER) Motion.mediaIn else Motion.enter(direction(1)) },
                // The screen below stays in place until the viewer covers it, and is there again when the viewer fades.
                exitTransition = { if (targetState.route == VIEWER) ExitTransition.KeepUntilTransitionsFinished else Motion.exit(direction(1)) },
                popEnterTransition = { if (initialState.route == VIEWER) EnterTransition.None else Motion.enter(direction(-1)) },
                popExitTransition = { if (initialState.route == VIEWER) Motion.mediaOut else Motion.exit(direction(-1)) },
            ) {
                mediaScreen(Tab.HOME.route, this@SharedTransitionLayout) { CompositionLocalProvider(LocalFlights provides flights) { tabs { HomeScreen(go) } } }
                mediaScreen(Tab.HISTORY.route, this@SharedTransitionLayout) { tabs { HistoryScreen(go) } }
                mediaScreen(Tab.LIBRARY.route, this@SharedTransitionLayout) { tabs { LibraryScreen(go) } }
                composable(Tab.SETTINGS.route) { CompositionLocalProvider(LocalFlood provides flood) { tabs { SettingsScreen(go) } } }
                mediaScreen(
                    RESULT, this@SharedTransitionLayout,
                    listOf(
                        navArgument("input") { type = NavType.StringType; defaultValue = "" },
                        navArgument("shared") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { ResultScreen(go) }
                composable(PROFILE) { ProfileScreen(go) }
                composable("login/{platform}") {
                    LoginScreen(Platform.valueOf(it.arguments?.getString("platform")!!), go)
                }
                composable(CUT) { CutScreen(go, moving) }
                composable("changes") { ChangesScreen(go) }
                mediaScreen("instagram", this@SharedTransitionLayout) { InstagramScreen(go) }
                composable(STORIES) { StoryScreen(go, moving) }
                composable("people/{followers}", listOf(navArgument("followers") { type = NavType.BoolType })) { PeopleScreen(go) }
                composable("trash") { TrashScreen(go) }
                composable("clean") { CleanScreen(go) }
                composable(RECAP, listOf(navArgument("from") { type = NavType.LongType }, navArgument("year") { type = NavType.BoolType })) { RecapScreen(go) }
                composable(FEED) {
                    val first = Preview(it.arguments?.getString("uri").orEmpty(), MediaType.valueOf(it.arguments?.getString("type")!!))
                    FeedScreen(remember { go.files(it.arguments?.getString("list"), first) }, go, moving)
                }
                mediaScreen(VIEWER, this@SharedTransitionLayout, origin = { nav.previousBackStackEntry?.route.orEmpty() }) {
                    val first = Preview(
                        it.arguments?.getString("uri").orEmpty(),
                        MediaType.valueOf(it.arguments?.getString("type")!!),
                        it.arguments?.getString("thumbnail").orEmpty(),
                    )
                    val files = remember { go.files(it.arguments?.getString("list"), first) }
                    ViewerScreen(files, files.indexOfFirst { p -> p.uri == first.uri }.coerceAtLeast(0), go)
                }
            }
        }
        AnimatedVisibility(
            (route == null || tab != null) && !hidden.value, Modifier.align(if (upright) Alignment.CenterStart else Alignment.BottomCenter),
            enter = if (upright) Motion.railIn else Motion.barIn, exit = if (upright) Motion.railOut else Motion.barOut,
        ) {
            // What scrolls through below the dock fades out instead of running into its words.
            val ground = MaterialTheme.colorScheme.surface
            Box(
                if (upright) Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)
                else Modifier.fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.45f to ground.copy(alpha = 0.85f), 1f to ground)) }
                    .padding(top = 24.dp, bottom = below + 10.dp).padding(horizontal = 14.dp),
                Alignment.Center,
            ) {
                Dock(tab, left, { queue.share(left) }, upright, flights, onTab = {
                    if (it != tab) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    nav.open(it)
                }, onFetch = ::fetch)
            }
        }
        UndoPill(bar, Modifier.align(Alignment.BottomCenter).padding(bottom = below + if (tab != null && !upright) DockRoom + 4.dp else if (route == VIEWER) 92.dp else 24.dp))
        FlightLayer(flights)
        FloodLayer(flood)
    }
}
