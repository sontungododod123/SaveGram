package com.savegram.app.ui.login

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.savegram.app.R
import com.savegram.app.data.net.Http
import com.savegram.app.data.net.WebHost
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.toast
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(private val accounts: AccountRepository) : ViewModel() {
    suspend fun capture(platform: Platform) = accounts.captureLogin(platform)
}

/** Shows the platform's own login page. The password goes straight to that page; the app only keeps the session cookie. */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(platform: Platform, go: Navigator, vm: LoginViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        delay(2_000) // the old session is being wiped from the WebView meanwhile
        while (!vm.capture(platform)) delay(1_000)
        context.toast(R.string.login_done)
        go.back()
    }
    Scaffold(
        topBar = {
            TopAppBar({ Text(stringResource(R.string.login_to, platform.label)) }, navigationIcon = { BackButton(go::back) })
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding()) {
            Text(
                stringResource(R.string.login_note), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AndroidView(
                factory = {
                    WebView(it).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = Http.USER_AGENT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.allowFileAccess = false
                        webViewClient = WebHost.SiteClient()
                        val start = if (platform == Platform.INSTAGRAM) "https://www.instagram.com/accounts/login/" else "https://www.tiktok.com/login"
                        // A second account needs a clean page, otherwise the first one is simply still logged in.
                        CookieManager.getInstance().removeAllCookies { loadUrl(start) }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.destroy() },
            )
        }
    }
}
