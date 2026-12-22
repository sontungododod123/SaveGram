package com.savegram.app

import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.AppNavigation
import com.savegram.app.ui.theme.SaveGramTheme
import com.savegram.app.ui.update.UpdateScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var webHost: WebHost
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var updater: AppUpdater

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Vietnamese is the default whatever the phone speaks; the choice made in the settings is kept from then on.
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("vi"))
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) readShare(intent)
        setContent {
            val config by settings.settings.collectAsStateWithLifecycle(AppSettings())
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
                            AppNavigation(shared)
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
        if (intent.action == Intent.ACTION_SEND && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            shared.value = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MAX_SHARED_CHARS)
        }
    }

    private companion object {
        const val MAX_SHARED_CHARS = 16_384

        /**
         * Text another app shared; the navigation takes it and sets it back to null. Outlives the activity because the
         * very first launch restarts it once to apply the language.
         */
        val shared = MutableStateFlow<String?>(null)
    }
}
