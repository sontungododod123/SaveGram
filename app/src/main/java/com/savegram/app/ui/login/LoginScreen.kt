package com.savegram.app.ui.login

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.WebSettings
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
class LoginViewModel @Inject constructor(private val accounts: AccountRepository, web: WebHost) : ViewModel() {
    init {
        web.closeFeed() // the login page starts without cookies, and an open list could not go on without its own
    }

    suspend fun capture(platform: Platform) = accounts.captureLogin(platform)
}

/**
 * Passkeys of another site only work in browsers and in that site's own app. A WebView nevertheless looks as if it had
 * them, and the request then goes nowhere. Saying "not available" at once lets the page offer its other ways.
 */
private const val NO_PASSKEYS = """
    (function(){
      try{delete window.PublicKeyCredential}catch(e){}
      var c=navigator.credentials;
      if(!c)return;
      ['get','create'].forEach(function(name){
        var original=c[name].bind(c);
        c[name]=function(o){
          return o&&o.publicKey?Promise.reject(new DOMException('Passkeys are not available here','NotAllowedError')):original(o);
        };
      });
    })()"""

/** The buttons of the passkey step can sit in a frame of accounts.meta.com, so that one is covered as well. */
private val LOGIN_ORIGINS = setOf(
    "https://*.instagram.com", "https://*.facebook.com", "https://*.meta.com", "https://*.tiktok.com",
)

internal fun allowedLoginDomains(platform: Platform): Set<String> = when (platform) {
    Platform.TIKTOK -> setOf("tiktok.com", "tiktokv.com", "tiktokcdn.com", "bytedance.com", "byteoversea.com", "accounts.google.com", "appleid.apple.com", "facebook.com")
    Platform.INSTAGRAM -> setOf("instagram.com", "facebook.com", "meta.com", "fb.com")
    Platform.FACEBOOK -> setOf("facebook.com", "fb.com", "meta.com", "messenger.com", "instagram.com")
}

/** Shows the platform's own login page. The password goes straight to that page; the app only keeps the session cookie. */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(platform: Platform, go: Navigator, vm: LoginViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val start = remember(platform) {
        when (platform) {
            Platform.TIKTOK -> "https://www.tiktok.com/login"
            Platform.INSTAGRAM -> "https://www.instagram.com/accounts/login/"
            Platform.FACEBOOK -> "https://m.facebook.com/login/"
        }
    }
    var passkey by remember { mutableStateOf(false) }
    var currentHost by remember(platform) { mutableStateOf(Uri.parse(start).host.orEmpty()) }
    LaunchedEffect(Unit) {
        delay(2_000) // the old session is being wiped from the WebView meanwhile
        while (!vm.capture(platform)) delay(1_000)
        context.toast(R.string.login_done)
        go.leave("login")
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.login_to, platform.label))
                        if (currentHost.isNotEmpty()) {
                            Text(currentHost, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { BackButton(go::back) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding()) {
            Text(
                stringResource(if (passkey) R.string.login_passkey else R.string.login_note), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (passkey) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AndroidView(
                factory = {
                    WebView(it).apply {
                        // Without this a WebView tells the page its height is 0, and pages that fill the screen stay empty.
                        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // Instagram and Facebook get the WebView's real name and answer with its phone layout. TikTok's phone
                        // page only wants to open its app, so it is asked for the desktop one.
                        if (platform == Platform.TIKTOK) settings.userAgentString = Http.USER_AGENT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // like any phone browser
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            WebViewCompat.addDocumentStartJavaScript(this, NO_PASSKEYS, LOGIN_ORIGINS)
                        }
                        webViewClient = object : WebHost.SiteClient(allowedLoginDomains(platform)) {
                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                val parsed = Uri.parse(url)
                                parsed.host?.takeIf { h -> h.isNotEmpty() }?.let { h -> currentHost = h }
                                passkey = "/passkey" in url.substringBefore('?')
                            }
                        }
                        // A second account needs a clean page, otherwise the first one is simply still logged in.
                        CookieManager.getInstance().removeAllCookies { loadUrl(start) }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = {
                    it.destroy()
                    runCatching { CookieManager.getInstance().apply { removeAllCookies(null); flush() } }
                },
            )
        }
    }
}
