package com.savegram.app

import android.app.UiModeManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.AppNavigation
import com.savegram.app.ui.Goal
import com.savegram.app.ui.common.Curtain
import com.savegram.app.ui.common.CurtainBehind
import com.savegram.app.ui.common.CurtainInFront
import com.savegram.app.ui.common.LocalCurtain
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Way
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.putAway
import com.savegram.app.ui.lock.AppLock
import com.savegram.app.ui.lock.LockScreen
import com.savegram.app.ui.theme.LocalOwnField
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.update.UpdateScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var webHost: WebHost
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var updater: AppUpdater
    @Inject lateinit var downloads: DownloadRepository
    @Inject lateinit var lock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_SaveGram) // so far it was Theme.SaveGram.Start
        super.onCreate(savedInstanceState)
        // Vietnamese is the default whatever the phone speaks; the choice made in the settings is kept from then on.
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("vi"))
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) readShare(intent)
        // Read before the first frame, a few milliseconds: otherwise the app starts light and then turns dark.
        val stored = runBlocking { settings.settings.first() }
        // Whoever was sent here for something, or comes back to where they were, wants to see that at once.
        if (savedInstanceState == null) way = if (stored.curtain && intent.action == Intent.ACTION_MAIN) Way.FULL else Way.NONE
        val curtain = Curtain(way)
        // Android would take its picture away with a movement of its own, but the first one of the curtain looks the same.
        if (way != Way.NONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) splashScreen.setOnExitAnimationListener { it.remove() }
        setContent {
            val config by settings.settings.collectAsStateWithLifecycle(stored)
            // Android then uses the same colours for the splash screen.
            LaunchedEffect(config.theme) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) applyNightMode(config.theme) }
            SideEffect { curtain.wanted = config.curtain }
            LaunchedEffect(config.locked) { hideFromRecents(config.locked) }
            LaunchedEffect(curtain) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    curtain.enter()
                    way = Way.NONE
                }
            }
            val needsUser by webHost.needsUser.collectAsStateWithLifecycle()
            val update by updater.pending.collectAsStateWithLifecycle()
            val locked = config.locked && lock.shut
            val kept = rememberSaveableStateHolder()
            SaveGramTheme(config.theme, config.accent) {
                val own = LocalOwnField.current
                SideEffect { curtain.own = own }
                Box(Modifier.fillMaxSize()) {
                    // TikTok pages render here, hidden behind the app until one of them needs the person.
                    AndroidView(
                        factory = { FrameLayout(it).also(webHost::attach) },
                        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = if (needsUser) 72.dp else 0.dp),
                        onRelease = webHost::detach,
                    )
                    // Moved aside instead of removed, so the screen behind keeps its state.
                    if (update == null) {
                        CurtainBehind(curtain)
                        Surface(Modifier.fillMaxSize().offset { IntOffset(if (needsUser && !locked) 100_000 else 0, 0) }.putAway(curtain)) {
                            CompositionLocalProvider(LocalCurtain provides curtain) {
                                // Taken out instead of covered: a dialog is a window of its own and would lie on top of the lock.
                                if (!locked) kept.SaveableStateProvider("app") { AppNavigation(shared, paste, goal, covered = needsUser) }
                                AnimatedVisibility(locked, enter = EnterTransition.None, exit = Motion.sheetOut) { LockScreen(open = !locked, lock::open) }
                            }
                        }
                    }
                    if (needsUser && !locked) VerifyBar(Modifier.align(Alignment.TopCenter))
                    update?.let { UpdateScreen(it, updater::download, updater::skip) }
                    CurtainInFront(curtain)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun VerifyBar(modifier: Modifier) {
        BackHandler(onBack = webHost::giveUp) // composed last, so it is asked before those of the app behind the page
        Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.verify_message), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                TextButton(onClick = webHost::giveUp) { Text(stringResource(R.string.close)) }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyNightMode(theme: ThemeMode) = getSystemService(UiModeManager::class.java).setApplicationNightMode(
        when (theme) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        },
    )

    /** Before Android 13 this is only possible together with a ban on screenshots. */
    private fun hideFromRecents(hide: Boolean) = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> setRecentsScreenshotEnabled(!hide)
        hide -> window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else -> window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStop() {
        lock.left()
        super.onStop()
    }

    override fun onStart() {
        lock.back() // first, so that nothing of the app is drawn before
        super.onStart()
        updater.check()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    private fun readShare(intent: Intent) {
        // Opened from the list of recent apps, Android repeats what was shared the last time.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_SEND -> shared.value = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MAX_SHARED_CHARS)
            ACTION_PASTE -> paste.value = true
            // Only the number of a download, never an address: any app may send this.
            ACTION_OPEN -> lifecycleScope.launch {
                val task = intent.getLongExtra(EXTRA_TASK, TASK_LIBRARY)
                val files = listOfNotNull(downloads.get(task)).previews()
                goal.value = if (task == TASK_QUEUE) Goal.Queue else if (task == TASK_CHANGES) Goal.Changes else if (files.isEmpty()) Goal.Library else Goal.Files(files)
            }
        }
    }

    companion object {
        /** Sent by the shortcut of the app's icon (res/xml/shortcuts.xml) and by [QuickTile]: downloads what was copied. */
        const val ACTION_PASTE = "com.savegram.app.PASTE"

        /** Sent by the notification that something was saved. Opens the file of the download [EXTRA_TASK], or the library. */
        const val ACTION_OPEN = "com.savegram.app.OPEN"
        const val EXTRA_TASK = "task"

        /** Instead of the number of a download. */
        const val TASK_LIBRARY = 0L
        const val TASK_QUEUE = -1L
        const val TASK_CHANGES = -2L
        const val MAX_SHARED_CHARS = 16_384

        /** The way in that has not come to its end yet. Outlives the activity for the same reason as [shared]. */
        private var way = Way.NONE

        /**
         * Text another app shared; the navigation takes it and sets it back to null. Outlives the activity because the
         * very first launch restarts it once to apply the language.
         */
        private val shared = MutableStateFlow<String?>(null)
        private val paste = MutableStateFlow(false)
        private val goal = MutableStateFlow<Goal?>(null)
    }
}
