package com.savegram.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.savegram.app.ui.history.HistoryScreen
import com.savegram.app.ui.home.HomeScreen
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.login.LoginScreen
import com.savegram.app.ui.profile.ProfileScreen
import com.savegram.app.ui.result.ResultScreen
import com.savegram.app.ui.settings.SettingsScreen
import com.savegram.app.ui.viewer.ViewerScreen
import kotlinx.coroutines.flow.MutableStateFlow

private enum class Tab(val route: String, val label: Int, val icon: ImageVector) {
    HOME("home", R.string.tab_downloads, Icons.Default.Download),
    HISTORY("history", R.string.tab_history, Icons.Default.History),
    LIBRARY("library", R.string.tab_library, Icons.Default.PhotoLibrary),
    SETTINGS("settings", R.string.tab_settings, Icons.Default.Settings),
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

@Composable
fun AppNavigation(shared: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val go = Navigator(nav)
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    val incoming by shared.collectAsStateWithLifecycle()
    LaunchedEffect(incoming) {
        incoming?.let {
            shared.value = null
            go.result(it, shared = true)
        }
    }

    Scaffold(
        bottomBar = {
            if (route == null || Tab.entries.any { it.route == route }) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.open(tab) },
                            icon = { Icon(tab.icon, null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        NavHost(nav, startDestination = Tab.HOME.route, modifier = Modifier.padding(padding)) {
            composable(Tab.HOME.route) { HomeScreen(go) }
            composable(Tab.HISTORY.route) { HistoryScreen(go) }
            composable(Tab.LIBRARY.route) { LibraryScreen(go) }
            composable(Tab.SETTINGS.route) { SettingsScreen(go) }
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
            composable("viewer?uri={uri}&type={type}") {
                ViewerScreen(
                    it.arguments?.getString("uri").orEmpty(),
                    MediaType.valueOf(it.arguments?.getString("type")!!),
                    go,
                )
            }
        }
    }
}
