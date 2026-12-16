package com.savegram.app.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.savegram.app.R
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.history.HistoryScreen
import com.savegram.app.ui.home.HomeScreen
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.login.LoginScreen
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.result.ResultScreen
import com.savegram.app.ui.settings.SettingsScreen
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.ViewerScreen
import kotlinx.coroutines.flow.MutableStateFlow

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
    fun back() {
        nav.popBackStack()
    }

    fun result(input: String, shared: Boolean = false) =
        nav.navigate("result?input=${Uri.encode(input)}&shared=$shared")

    fun profile(platform: Platform, username: String, replace: Boolean = false) =
        nav.navigate("profile/$platform/${Uri.encode(username)}") {
            if (replace) popUpTo(RESULT) { inclusive = true }
        }

    fun login(platform: Platform) = nav.navigate("login/$platform")

    fun settings() = nav.open(Tab.SETTINGS)

    fun viewer(uri: String, type: MediaType) = nav.navigate("viewer?uri=${Uri.encode(uri)}&type=$type")
}

private fun NavController.open(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

private const val RESULT = "result?input={input}&shared={shared}"
private const val VIEWER = "viewer?uri={uri}&type={type}"

private val NavBackStackEntry.route get() = destination.route
private fun tabIndex(route: String?) = Tab.entries.indexOfFirst { it.route == route }

/** Between tabs the order in the bar decides where the new screen comes from, elsewhere [otherwise]. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.direction(otherwise: Int): Int {
    val from = tabIndex(initialState.route)
    val to = tabIndex(targetState.route)
    return if (from >= 0 && to >= 0) (if (to > from) 1 else -1) else otherwise
}

@Composable
fun AppNavigation(shared: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val go = Navigator(nav)
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.isDark

    val incoming by shared.collectAsStateWithLifecycle()
    LaunchedEffect(incoming) {
        incoming?.let {
            shared.value = null
            go.result(it, shared = true)
        }
    }

    Scaffold(
        bottomBar = {
            AnimatedVisibility(route == null || tabIndex(route) >= 0, enter = Motion.barIn, exit = Motion.barOut) {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    NavigationBar(
                        containerColor = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                        tonalElevation = 0.dp,
                    ) {
                        Tab.entries.forEach { tab ->
                            val selected = route == tab.route
                            val scale = animateFloatAsState(if (selected) 1.12f else 1f, Motion.touch, label = "tab")
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    nav.open(tab)
                                },
                                icon = {
                                    Icon(
                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        null,
                                        Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                                    )
                                },
                                label = { Text(stringResource(tab.label)) },
                            )
                        }
                    }
                }
            }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        // Only the tabs make room for the bar. If everything did, the whole screen would jump once the bar has slid away.
        val tabs = Modifier.padding(padding)
        NavHost(
            nav, startDestination = Tab.HOME.route,
            enterTransition = { Motion.enter(direction(1)) },
            exitTransition = { if (targetState.route == VIEWER) fadeOut(Motion.rowOut) else Motion.exit(direction(1)) },
            popEnterTransition = { if (initialState.route == VIEWER) Motion.still else Motion.enter(direction(-1)) },
            popExitTransition = { Motion.exit(direction(-1)) },
        ) {
            composable(Tab.HOME.route) { Box(tabs) { HomeScreen(go) } }
            composable(Tab.HISTORY.route) { Box(tabs) { HistoryScreen(go) } }
            composable(Tab.LIBRARY.route) { Box(tabs) { LibraryScreen(go) } }
            composable(Tab.SETTINGS.route) { Box(tabs) { SettingsScreen(go) } }
            composable(
                RESULT,
                listOf(
                    navArgument("input") { type = NavType.StringType; defaultValue = "" },
                    navArgument("shared") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { ResultScreen(go) }
            composable("profile/{platform}/{username}") { ProfileScreen(go) }
            composable("login/{platform}") {
                LoginScreen(Platform.valueOf(it.arguments?.getString("platform")!!), go)
            }
            composable(VIEWER, enterTransition = { Motion.zoomIn }, popExitTransition = { Motion.zoomOut }) {
                ViewerScreen(
                    it.arguments?.getString("uri").orEmpty(),
                    MediaType.valueOf(it.arguments?.getString("type")!!),
                    go,
                )
            }
        }
    }
}
