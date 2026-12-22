package com.savegram.app

import android.app.UiModeManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.AppNavigation
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.update.UpdateScreen
import com.savegram.app.ui.viewer.Preview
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Vietnamese is the default whatever the phone speaks; the choice made in the settings is kept from then on.
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("vi"))
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) readShare(intent)
        // Read before the first frame, a few milliseconds: otherwise the app starts light and then turns dark.
        val stored = runBlocking { settings.settings.first() }
        setContent {
            val config by settings.settings.collectAsStateWithLifecycle(stored)
            // Android then uses the same colours for the splash screen.
            LaunchedEffect(config.theme) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) applyNightMode(config.theme) }
            val needsUser by webHost.needsUser.collectAsStateWithLifecycle()
            val update by updater.pending.collectAsStateWithLifecycle()
            SaveGramTheme(config.theme) {
                Box(Modifier.fillMaxSize()) {
                    // TikTok pages render here, hidden behind the app until one of them needs the person.
                    AndroidView(
                        factory = { FrameLayout(it).also(webHost::attach) },
                        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = if (needsUser) 72.dp else 0.dp),
                        onRelease = webHost::detach,
                    )
                    // Moved aside instead of removed, so the screen behind keeps its state.
                    if (update == null) {
                        Surface(Modifier.fillMaxSize().offset { IntOffset(if (needsUser) 100_000 else 0, 0) }) {
                            AppNavigation(shared, paste, opened, covered = needsUser)
                        }
                    }
                    if (needsUser) VerifyBar(Modifier.align(Alignment.TopCenter))
                    update?.let { UpdateScreen(it, updater::download, updater::skip) }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun VerifyBar(modifier: Modifier) {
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

    override fun onStart() {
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
            ACTION_OPEN -> lifecycleScope.launch { opened.value = listOfNotNull(downloads.get(intent.getLongExtra(EXTRA_TASK, 0))).previews() }
        }
    }

    companion object {
        /** Sent by the shortcut of the app's icon (res/xml/shortcuts.xml) and by [QuickTile]: downloads what was copied. */
        const val ACTION_PASTE = "com.savegram.app.PASTE"

        /** Sent by the notification that something was saved. Opens the file of the download [EXTRA_TASK], or the library. */
        const val ACTION_OPEN = "com.savegram.app.OPEN"
        const val EXTRA_TASK = "task"
        private const val MAX_SHARED_CHARS = 16_384

        /**
         * Text another app shared; the navigation takes it and sets it back to null. Outlives the activity because the
         * very first launch restarts it once to apply the language.
         */
        private val shared = MutableStateFlow<String?>(null)
        private val paste = MutableStateFlow(false)
        private val opened = MutableStateFlow<List<Preview>?>(null)
    }
}
