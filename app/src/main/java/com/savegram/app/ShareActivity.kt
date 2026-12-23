package com.savegram.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.result.ResultViewModel
import com.savegram.app.ui.share.ShareCard
import com.savegram.app.ui.theme.SaveGramTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** What another app shares is answered in a card on top of it, so that nobody has to leave the place where they were. */
@AndroidEntryPoint
class ShareActivity : AppCompatActivity() {
    @Inject lateinit var webHost: WebHost
    @Inject lateinit var settings: SettingsRepository

    /** Goes up with everything that is shared while the card is open. The new one takes its place. */
    private var round by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!take(intent)) return finish()
        val stored = runBlocking { settings.settings.first() }
        setContent {
            val config by settings.settings.collectAsStateWithLifecycle(stored)
            val needsUser by webHost.needsUser.collectAsStateWithLifecycle()
            SaveGramTheme(config.theme, config.accent) {
                Box(Modifier.fillMaxSize()) {
                    // Some links can only be read by a page in a window that is open. Nobody sees it until it needs the person.
                    val pages = remember { FrameLayout(this@ShareActivity) }
                    LifecycleStartEffect(pages) {
                        webHost.attach(pages)
                        onStopOrDispose { }
                    }
                    AndroidView({ pages }, Modifier.fillMaxSize().graphicsLayer { alpha = if (needsUser) 1f else 0.004f }, onRelease = webHost::detach)
                    key(round) { ShareCard(hiltViewModel<ResultViewModel>(key = "share$round"), needsUser, webHost::giveUp, ::openApp, ::finish) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (take(intent)) round++
    }

    /** Hands the text on to the view model, which reads what the activity was started with. */
    private fun take(intent: Intent): Boolean {
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            else -> null
        }?.toString()?.take(MainActivity.MAX_SHARED_CHARS) ?: return false
        setIntent(Intent(intent).replaceExtras(Bundle()).putExtra("input", text).putExtra("shared", true))
        return true
    }

    /** With a [file], one of the downloads, that is shown; otherwise what was shared is looked at in the app itself. */
    private fun openApp(file: Long?) {
        val app = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(
            if (file != null) app.setAction(MainActivity.ACTION_OPEN).putExtra(MainActivity.EXTRA_TASK, file)
            else app.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, intent.getStringExtra("input")),
        )
        finish()
    }

    override fun finish() {
        super.finish()
        // The card has gone down by itself.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
