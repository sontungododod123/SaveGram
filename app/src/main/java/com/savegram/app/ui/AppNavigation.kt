package com.savegram.app.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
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
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.common.BarSymbols
import com.savegram.app.ui.common.ClipReader
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.SharedMedia
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.history.HistoryScreen
import com.savegram.app.ui.home.HomeScreen
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.login.LoginScreen
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.result.ResultScreen
import com.savegram.app.ui.settings.SettingsScreen
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.CutScreen
import com.savegram.app.ui.viewer.FeedScreen
import com.savegram.app.ui.viewer.Preview
import com.savegram.app.ui.viewer.ViewerScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

private enum class Tab(
    val route: String,
    val label: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("home", R.string.tab_downloads, Icons.Filled.Download, Icons.Outlined.Download),
    HISTORY("history", R.string.tab_history, Icons.Filled.History, Icons.Outlined.History),
    LIBRARY("library", R.string.tab_library, Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary),
    SETTINGS("settings", R.string.tab_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
}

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

    fun result(input: String, shared: Boolean = false) =
        once("result $input") { nav.navigate("result?input=${Uri.encode(input)}&shared=$shared") }

    fun profile(platform: Platform, username: String, replace: Boolean = false) = once("profile $platform $username") {
        nav.navigate("profile/$platform/${Uri.encode(username)}") {
            if (replace) popUpTo(RESULT) { inclusive = true }
        }
    }

    fun login(platform: Platform) = once("login $platform") { nav.navigate("login/$platform") }

    fun settings() = nav.open(Tab.SETTINGS)
    fun library() = nav.open(Tab.LIBRARY)

    /** The files of the viewers that are open, as there is no room for them in an address. One can lead to another. */
    private val lists = LinkedHashMap<String, SnapshotStateList<Preview>>()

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

    /** What was handed to [viewer] or [feed], without what was deleted since. Only [first] is left once Android has ended the app in between. */
    fun files(list: String?, first: Preview): SnapshotStateList<Preview> = lists[list] ?: mutableStateListOf(first)

    /** The file at [uri] was deleted. The viewer that has just [shown] it keeps its last one until it has closed. */
    fun gone(uri: String, shown: List<Preview>) = lists.values.forEach { list -> if (list !== shown || list.size > 1) list.removeAll { it.uri == uri } }

    private companion object {
        const val MAX_LISTS = 6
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
private val BLACK = setOf(VIEWER, CUT, FEED)

/** These have a coloured or black block under the clock. */
private val DARK_TOP = BLACK + setOf(Tab.HOME.route, PROFILE)

/** How many files are still to come, for the badge on the first tab. */
@HiltViewModel
class BarViewModel @Inject constructor(downloads: DownloadRepository) : ViewModel() {
    val left = downloads.left().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}

/**
 * [paste] is set to download what was copied, by a button outside the app, and [opened] by the notification about a saved file; no
 * file stands for the library. [covered]: something else lies on top.
 */
@Composable
fun AppNavigation(shared: MutableStateFlow<String?>, paste: MutableStateFlow<Boolean>, opened: MutableStateFlow<List<Preview>?>, covered: Boolean = false) {
    val nav = rememberNavController()
    val go = remember(nav) { Navigator(nav) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.isDark
    val left by hiltViewModel<BarViewModel>().left.collectAsStateWithLifecycle()

    val incoming by shared.collectAsStateWithLifecycle()
    // Right after the start there is nothing to navigate in yet.
    LaunchedEffect(incoming, entry == null) {
        if (entry != null) incoming?.let {
            shared.value = null
            go.result(it, shared = true)
        }
    }

    val opening by opened.collectAsStateWithLifecycle()
    LaunchedEffect(opening, entry == null) {
        val files = opening
        if (entry == null || files == null) return@LaunchedEffect
        opened.value = null
        if (files.isEmpty()) go.library() else go.viewer(files, files[0].uri)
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

    BarSymbols(top = !dark && (covered || route !in DARK_TOP), bottom = !dark && (covered || route !in BLACK))

    Scaffold(
        bottomBar = {
            AnimatedVisibility(route == null || tabIndex(route) >= 0, enter = Motion.barIn, exit = Motion.barOut) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        Tab.entries.forEach { tab ->
                            val selected = route == tab.route
                            val scale = animateFloatAsState(if (selected) 1.08f else 1f, Motion.touch, label = "tab")
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    nav.open(tab)
                                },
                                icon = {
                                    BadgedBox({
                                        // The list itself says it better.
                                        if (tab == Tab.HOME && !selected && left > 0) {
                                            val words = pluralStringResource(R.plurals.files_left, left, left)
                                            Badge(Modifier.semantics { contentDescription = words }, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary) {
                                                Text(if (left > 99) "99+" else "$left")
                                            }
                                        }
                                    }) {
                                        Icon(
                                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            null,
                                            Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                                        )
                                    }
                                },
                                label = { FittingText(stringResource(tab.label)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondary,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondary,
                                ),
                            )
                        }
                    }
                }
            }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        // Only the tabs make room for the bar. If everything did, the whole screen would jump once the bar has slid away.
        // Opaque, because the back gesture shrinks the screen on top of the one below.
        val tabs = Modifier.background(MaterialTheme.colorScheme.surface).padding(padding)
        SharedTransitionLayout {
            NavHost(
                nav, startDestination = Tab.HOME.route,
                enterTransition = { if (targetState.route == VIEWER) Motion.mediaIn else Motion.enter(direction(1)) },
                // The screen below stays in place until the viewer covers it, and is there again when the viewer fades.
                exitTransition = { if (targetState.route == VIEWER) ExitTransition.KeepUntilTransitionsFinished else Motion.exit(direction(1)) },
                popEnterTransition = { if (initialState.route == VIEWER) EnterTransition.None else Motion.enter(direction(-1)) },
                popExitTransition = { if (initialState.route == VIEWER) Motion.mediaOut else Motion.exit(direction(-1)) },
            ) {
                mediaScreen(Tab.HOME.route, this@SharedTransitionLayout) { Box(tabs) { HomeScreen(go) } }
                mediaScreen(Tab.HISTORY.route, this@SharedTransitionLayout) { Box(tabs) { HistoryScreen(go) } }
                mediaScreen(Tab.LIBRARY.route, this@SharedTransitionLayout) { Box(tabs) { LibraryScreen(go) } }
                composable(Tab.SETTINGS.route) { Box(tabs) { SettingsScreen(go) } }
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
    }
}
