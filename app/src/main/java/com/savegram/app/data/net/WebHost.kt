package com.savegram.app.data.net

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.extractor.TikTokParser
import com.savegram.app.data.extractor.parseJsonObject
import com.savegram.app.data.extractor.str
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Platform
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Collections
import java.util.WeakHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Opens TikTok pages in a real browser engine and reads what they loaded. TikTok refuses plain HTTP clients, so its own
 * page does the talking; this class only watches. It never answers a CAPTCHA: when one blocks the page, [needsUser]
 * turns true and the activity brings the page to the front for the person to solve.
 *
 * Instagram and Facebook lists are read the same way, see [readPage].
 */
@Singleton
open class WebHost @Inject constructor(
    @ApplicationContext private val app: Context,
    private val accounts: AccountStore,
    private val jar: SessionCookieJar,
) {
    /** A page that stays open so that scrolling it can load more of the list. */
    private class Feed(val url: String, val web: WebView, val bodies: Channel<String>, val marks: List<String> = emptyList()) {
        /** Received, but nobody has asked for it yet. */
        val spare = ArrayList<String>()

        /** Marks whose data came with the page itself; that is handed out once. */
        val embeddedRead = HashSet<String>()

        /** Marks something was handed out for. */
        @Volatile var given = emptySet<String>()

        /** Whether the page brings the first list under [wanted] without being asked again. */
        fun brings(url: String, wanted: List<String>) = this.url == url && marks.containsAll(wanted) && wanted.none { it in given }
    }

    private val mutex = Mutex()
    private val _needsUser = MutableStateFlow(false)
    val needsUser: StateFlow<Boolean> = _needsUser

    // Touched on the main thread only.
    private val containers = LinkedHashSet<ViewGroup>()
    private val container: ViewGroup? get() = containers.lastOrNull()
    @Volatile private var feed: Feed? = null
    private var abandoned = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var idle: Job? = null

    /** Pages whose browser process has died, mostly for lack of memory while the app was in the background. They never answer again. */
    private val dead: MutableSet<WebView> = Collections.newSetFromMap(WeakHashMap())

    /** Answers of the pages are unpacked here, one after the other, so that their order is kept. */
    private val reader = Dispatchers.Default.limitedParallelism(1)

    /** Whether the browser engine has been loaded. The first time that keeps the main thread busy for a good while. */
    private var started = false

    /** Somebody is logging in. All pages share their cookies, so the others have to wait. */
    private val login = MutableStateFlow(false)

    fun beginLogin() {
        login.value = true
        closeFeed() // the login page starts without cookies, and an open list could not go on without its own
    }

    fun endLogin() {
        login.value = false
    }

    /**
     * [view] lies under the UI of a window: a WebView that is not attached to one never renders or scrolls. Of several windows the one that was
     * attached last is in front.
     */
    fun attach(view: ViewGroup) {
        containers -= view
        containers += view
    }

    fun detach(view: ViewGroup) {
        if (feed?.web?.parent === view) closeFeed()
        containers -= view
    }

    /** The person closed the verification page. */
    fun giveUp() {
        abandoned = true
    }

    /** JSON embedded in the page at [url]. */
    suspend fun readData(url: String): String = onMain {
        val (web, _) = open(url)
        try {
            awaitUser { dataOf(web) }.also { adoptCookies() }
        } finally {
            close(web)
        }
    }

    /** Opens [url] as the current feed and returns its embedded JSON. */
    suspend fun openFeed(url: String): String = onMain {
        closeFeed()
        val (web, bodies) = open(url)
        feed = Feed(url, web, bodies)
        awaitUser { dataOf(web) }.also { adoptCookies() }
    }

    fun isFeedOpen(url: String) = feed?.url == url

    /** Next list the feed page receives; [scroll] asks for more the way a person would. */
    suspend fun nextList(url: String, scroll: Boolean): String = onMain {
        val current = feed?.takeIf { it.url == url } ?: throw AppException(ErrorKind.UNKNOWN, "feed closed")
        var polls = 0
        try {
            awaitUser {
                checkAlive(current.web)
                if (scroll && polls++ % 4 == 0) current.web.evaluateJavascript(SCROLL, null)
                current.bodies.tryReceive().getOrNull()
            }.also { adoptCookies() }
        } catch (e: AppException) {
            if (!scroll) closeFeed() // a page asks for its first list once, so another try needs a new page
            throw e
        }
    }

    /**
     * JSON that the Instagram or Facebook page at [url] brings along or receives under one of [keys]. With [scroll] the page stays open
     * and every call returns the next list, without it the page is closed at once. It also stays open to [keep] what else it receives
     * under these keys, until that is asked for.
     */
    open suspend fun readPage(url: String, keys: List<String>, scroll: Boolean, keep: List<String> = emptyList()): String = onMain {
        val before = feed
        try {
            nextBody(url, keys.map(::mark), scroll, keep.map(::mark))
        } finally {
            if (!scroll && keep.isEmpty() && feed !== before) closeFeed()
        }
    }

    /** Whether [readPage] would answer from the page that is open already, which costs no request. */
    open fun holds(url: String, keys: List<String>): Boolean = feed?.brings(url, keys.map(::mark)) == true

    /** The page that was kept open is of no use. */
    open suspend fun leave() = onMain { closeFeed() }

    /** A key that begins with a quote is looked for as it is. */
    private fun mark(key: String) = if (key.startsWith('"')) key else "\"$key\":{"

    /**
     * Opens [url] and hands [read] everything the page brings along or receives under one of [keys], until [read] makes
     * something of it. Null if that never happens.
     */
    suspend fun <T : Any> readUntil(url: String, keys: List<String>, read: (String) -> T?): T? = onMain {
        val marks = keys.map { "\"$it\":{" }
        val (web, bodies) = open(url, marks)
        val embedded = ALL_EMBEDDED.replace("MARKS", JsonArray(marks.map(::JsonPrimitive)).toString())
        try {
            withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                var found: T? = null
                var known = 0
                var polls = 0
                while (found == null) {
                    delay(500)
                    val next = bodies.tryReceive()
                    next.exceptionOrNull()?.let { throw it }
                    val text = next.getOrNull() ?: evaluate(web, embedded)?.takeIf { it.length != known }?.also { known = it.length }
                    if (text != null) found = withContext(Dispatchers.Default) { read(text) }
                    // Facebook may ask first whether the story should really be opened.
                    if (++polls == 12) web.evaluateJavascript(VIEW_STORY, null)
                }
                found
            } ?: if ("/login" in web.url.orEmpty()) throw AppException(ErrorKind.LOGIN_REQUIRED) else null
        } finally {
            close(web)
        }
    }

    /** The highlights shown on the Facebook profile at [url] as {"list":[{id,title,cover}]}, or null if it shows none. */
    suspend fun readHighlights(url: String): String? = onMain {
        val (web, _) = open(url, emptyList())
        try {
            withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                var found: String? = null
                while (found == null) {
                    delay(1_000)
                    found = evaluate(web, HIGHLIGHTS)
                }
                found
            } ?: if ("/login" in web.url.orEmpty()) throw AppException(ErrorKind.LOGIN_REQUIRED) else null
        } finally {
            close(web)
        }
    }

    private suspend fun nextBody(url: String, marks: List<String>, scroll: Boolean, keep: List<String>): String {
        // What was handed out already comes again only with a new page, or further down on this one.
        val current = feed?.takeIf { it.brings(url, marks) || (scroll && it.url == url && it.marks.containsAll(marks)) } ?: run {
            closeFeed()
            val (web, bodies) = open(url, marks + keep)
            Feed(url, web, bodies, marks + keep).also { feed = it }
        }
        val embedded = EMBEDDED.replace("MARKS", JsonArray(marks.map(::JsonPrimitive)).toString())
        return withTimeoutOrNull(PAGE_TIMEOUT_MS) {
            var polls = 0
            var body: String? = null
            while (body == null) {
                body = current.take(marks)
                if (body != null) break
                // Looking through the page and moving it is work for the phone, a glance at what has arrived is not.
                if (polls % 5 == 0) {
                    checkAlive(current.web)
                    if (!current.embeddedRead.containsAll(marks)) body = evaluate(current.web, embedded)?.also { current.embeddedRead += marks }
                    if (body != null) break
                }
                if (scroll && polls % 20 == 0) current.web.evaluateJavascript(SCROLL, null)
                polls++
                delay(100)
                while (true) {
                    val next = current.bodies.tryReceive()
                    next.exceptionOrNull()?.let {
                        closeFeed()
                        throw it
                    }
                    current.spare += next.getOrNull() ?: break
                }
            }
            body
        }?.also { current.given += marks }?.also { platformOfHost(Uri.parse(url).host.orEmpty())?.let(::adoptCookies) } ?: run {
            val page = current.web.url.orEmpty()
            closeFeed()
            throw AppException(
                when {
                    "/login" in page -> ErrorKind.LOGIN_REQUIRED
                    "/challenge/" in page || "/checkpoint/" in page -> ErrorKind.CHECKPOINT
                    else -> ErrorKind.PARSE
                },
                "nothing received",
            )
        }
    }

    /** The oldest answer under one of [wanted]. It stays when something else in it was not asked for yet. */
    private fun Feed.take(wanted: List<String>): String? {
        val index = spare.indexOfFirst { body -> wanted.any { it in body } }
        if (index < 0) return null
        val later = marks.filter { it !in wanted && it !in given }
        return if (later.any { it in spare[index] } && wanted.none { it in given }) spare[index] else spare.removeAt(index)
    }

    /** Opens a profile, taps the avatar like a visitor would and returns the story list it loads, or null if there is none. */
    suspend fun readStories(url: String): String? = onMain {
        val (web, bodies) = open(url, STORY_LIST)
        try {
            awaitUser { dataOf(web) }
            withTimeoutOrNull(STORY_TIMEOUT_MS) {
                var body: String? = null
                while (body == null) {
                    web.evaluateJavascript(OPEN_STORY, null)
                    body = withTimeoutOrNull(3_000) { bodies.receive() }?.takeIf { "\"itemList\"" in it }
                }
                body
            }.also { adoptCookies() }
        } finally {
            close(web)
        }
    }

    fun closeFeed() {
        val existing = feed
        feed = null
        existing?.let { close(it.web) }
    }

    /** Clears all cookies from the WebView store and waits briefly for the callback. */
    suspend fun clearCookies() {
        withTimeoutOrNull(1_000L) {
            suspendCancellableCoroutine { done ->
                runCatching {
                    CookieManager.getInstance().apply {
                        removeAllCookies {
                            this@WebHost.flush()
                            if (done.isActive) done.resume(Unit)
                        }
                    }
                }.onFailure {
                    if (done.isActive) done.resume(Unit)
                }
            }
        }
    }

    /** Puts the active account's session into the WebView store, so pages open as that account. */
    fun syncSession(platform: Platform) {
        val manager = CookieManager.getInstance()
        parseCookieHeader(accounts.active(platform)?.cookie).forEach { (name, value) ->
            if (!isValidCookiePart(name, value)) return@forEach
            val attrs = if (isHttpOnlyCookie(name)) "; Secure; HttpOnly" else "; Secure"
            manager.setCookie(platform.homeUrl, "$name=$value; Domain=.${platform.domain}; Path=/$attrs")
        }
    }

    private suspend fun <T> onMain(block: suspend () -> T): T {
        withContext(Dispatchers.IO) { accounts.accounts } // first read decrypts a file
        return mutex.withLock {
            login.first { !it }
            withContext(Dispatchers.Main) {
                idle?.cancel()
                feed?.web?.onResume()
                try {
                    block()
                } finally {
                    if (feed != null) idle = scope.launch { rest() }
                }
            }
        }
    }

    /**
     * A page nobody scrolls would go on animating behind the app, which costs battery and smoothness. It is closed much later
     * only: a new one starts at the top of the list again, and each page on the way down is one more request.
     */
    private suspend fun rest() {
        delay(FEED_PAUSE_MS)
        feed?.web?.onPause()
        delay(FEED_CLOSE_MS)
        mutex.withLock { closeFeed() }
    }

    /** Polls [read]. When it stays null, a CAPTCHA is the likely reason, so the page is shown to the person. */
    private suspend fun <T> awaitUser(read: suspend () -> T?): T {
        suspend fun poll(): T {
            while (true) {
                read()?.let { return it }
                if (abandoned) throw AppException(ErrorKind.VERIFY, "closed by user")
                delay(500)
            }
        }
        abandoned = false
        withTimeoutOrNull(PAGE_TIMEOUT_MS) { poll() }?.let { return it }
        if (container == null || currentCoroutineContext()[Unasked] != null) throw AppException(ErrorKind.VERIFY, "page did not load in background")
        _needsUser.value = true
        try {
            return withTimeoutOrNull(USER_TIMEOUT_MS) { poll() } ?: throw AppException(ErrorKind.VERIFY, "timeout")
        } finally {
            _needsUser.value = false
        }
    }

    private suspend fun dataOf(web: WebView): String? =
        evaluate(web, "(function(){var e=document.getElementById('${TikTokParser.DATA_ELEMENT}');return e?e.textContent:null})()")

    /** Result of a script that returns text or null. */
    private suspend fun evaluate(web: WebView, script: String): String? {
        checkAlive(web)
        val answer = suspendCancellableCoroutine<String?> { done -> web.evaluateJavascript(script) { if (done.isActive) done.resume(it) } }
        if (answer == null || answer == "null") return null
        return withContext(Dispatchers.Default) { runCatching { Json.parseToJsonElement(answer).jsonPrimitive }.getOrNull()?.takeIf { it.isString }?.content }
    }

    private fun checkAlive(web: WebView) {
        if (web in dead) throw AppException(ErrorKind.UNKNOWN, "browser process gone")
    }

    private fun onDeath(web: WebView) {
        AppLog.d("web", "browser process gone")
        dead += web
        if (feed?.web === web) closeFeed()
    }

    private fun adoptCookies(platform: Platform = Platform.TIKTOK) =
        jar.adopt(platform, parseCookieHeader(CookieManager.getInstance().getCookie(platform.homeUrl)))

    private suspend fun open(url: String, marks: List<String>) =
        open(url, platformOfHost(Uri.parse(url).host.orEmpty())!!) { _, body -> marks.any { it in body } }

    private suspend fun open(url: String, lists: Regex = VIDEO_LIST) = open(url, Platform.TIKTOK) { address, _ -> lists.containsMatchIn(address) }

    /** [wanted] picks from the address and the text of what the page receives. */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun open(url: String, platform: Platform, wanted: (String, String) -> Boolean): Pair<WebView, Channel<String>> {
        val tiktok = platform == Platform.TIKTOK
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            throw AppException(ErrorKind.VERIFY, "Android System WebView is too old")
        }
        if (!started) {
            delay(ENGINE_MS) // the screen that asks for this is still sliding in, and would stop on its way
            started = true
        }
        // An open list goes on with the cookies its page was given, so another page opened meanwhile leaves them alone.
        if (feed == null) clearCookies()
        syncSession(platform)
        val bodies = Channel<String>(Channel.UNLIMITED)
        val web = WebView(container?.context ?: app)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = Http.USER_AGENT
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        val allowed = platformAllowedDomains(platform)
        web.webViewClient = if (tiktok) SiteClient(allowed, ::onDeath) else object : SiteClient(allowed, ::onDeath) {
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (errorResponse.statusCode == 429 && "/graphql" in request.url.path.orEmpty()) bodies.close(AppException(ErrorKind.RATE_LIMITED, "HTTP 429 in page"))
            }
        }
        val origins = setOf(platform.homeUrl.removeSuffix("/"))
        WebViewCompat.addWebMessageListener(web, "SaveGram", origins) { _, message, _, isMainFrame, _ ->
            val text = message.data.orEmpty()
            if (isMainFrame) scope.launch(reader) {
                val json = parseJsonObject(text)
                val body = json.str("b")
                val wants = !body.isNullOrBlank() && wanted(json.str("u").orEmpty(), body)
                if (platform == Platform.FACEBOOK) AppLog.d("web", "answer: ${body?.length ?: 0} characters, wanted: $wants")
                // Only the names of the lists, nothing of what is in them: they are what has to be known when Instagram changes something.
                if (platform == Platform.INSTAGRAM && AppLog.enabled && body != null) AppLog.d("web", "answer: ${LIST_NAMES.findAll(body).map { it.value }.distinct().take(6).joinToString()}, ${body.length} characters, wanted: $wants")
                if (tiktok) AppLog.d("web", "list ${json.str("u")?.substringBefore('?')}: ${body?.length ?: 0} characters")
                // TikTok answers a visitor it takes for a robot with nothing at all. That is no list, so the wait goes on.
                if (wants) bodies.trySend(body)
            }
        }
        WebViewCompat.addDocumentStartJavaScript(web, WATCH_LISTS, origins)
        container?.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ?: web.layout(0, 0, 1080, 1920)
        AppLog.d("web", "open $url")
        web.loadUrl(url)
        return web to bodies
    }

    private fun close(web: WebView) {
        dead += web // whoever still waits for an answer would never get one
        (web.parent as? ViewGroup)?.removeView(web)
        web.stopLoading()
        web.destroy()
        if (feed == null && !login.value) runCatching { CookieManager.getInstance().removeAllCookies { flush() } }
    }

    /** Waits until the cookies are stored, so not on the main thread. */
    private fun flush() {
        scope.launch(Dispatchers.IO) { runCatching { CookieManager.getInstance().flush() } }
    }

    private fun platformAllowedDomains(platform: Platform): Set<String> = when (platform) {
        Platform.TIKTOK -> setOf("tiktok.com", "tiktokv.com", "tiktokcdn.com", "bytedance.com", "byteoversea.com")
        Platform.INSTAGRAM -> setOf("instagram.com", "facebook.com", "meta.com")
        Platform.FACEBOOK -> setOf("facebook.com", "fb.com", "meta.com", "messenger.com")
    }

    /** Keeps the page on HTTPS and within [allowedDomains]: TikTok tries to jump into its app through custom schemes. */
    open class SiteClient(
        private val allowedDomains: Set<String> = emptySet(),
        private val onDeath: (WebView) -> Unit = {},
    ) : WebViewClient() {
        fun isAllowedUrl(url: Uri?): Boolean {
            if (url?.scheme?.lowercase() != "https") return false
            if (allowedDomains.isEmpty()) return true
            val host = url.host?.lowercase() ?: return false
            return allowedDomains.any { host == it || host.endsWith(".$it") }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val allowed = isAllowedUrl(request.url)
            if (!allowed) AppLog.d("web", "blocked ${request.url.scheme}://${request.url.host}")
            return !allowed
        }

        // Without this, a crashed renderer takes the whole app down.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            (view.parent as? ViewGroup)?.removeView(view)
            onDeath(view)
            return true
        }

        // Also called when a page changes its address without loading. The query is left out: login pages keep tokens there.
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
            AppLog.d("web", "page ${url.substringBefore('?').substringBefore('#')}")
    }

    /** In the context of work nobody has asked for: no page is brought to the front for it. */
    class Unasked : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Unasked>
    }

    private companion object {
        const val PAGE_TIMEOUT_MS = 20_000L
        const val ENGINE_MS = 320L
        const val FEED_PAUSE_MS = 5_000L
        const val FEED_CLOSE_MS = 10 * 60_000L
        const val USER_TIMEOUT_MS = 5 * 60_000L
        const val STORY_TIMEOUT_MS = 15_000L

        val LIST_NAMES = Regex("x[a-z]{2}_api__\\w+")
        val VIDEO_LIST = Regex("/api/(post|creator)/item_list")
        val STORY_LIST = Regex("/api/story/item_list")

        /** Hands the app a copy of every list the page receives; requests themselves are left untouched. */
        const val WATCH_LISTS = """
            (function(){
              if(window.__sg)return; window.__sg=1;
              var hit=function(u){return /\/api\/(post|creator|story)\/item_list|\/graphql/.test(u)};
              var send=function(u,t){try{SaveGram.postMessage(JSON.stringify({u:u,b:t}))}catch(e){}};
              var f=window.fetch;
              window.fetch=function(){
                var a=arguments,u=String((a[0]&&a[0].url)||a[0]),p=f.apply(this,a);
                if(hit(u))p.then(function(r){return r.clone().text().then(function(t){send(u,t)})}).catch(function(){});
                return p;
              };
              var o=XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open=function(m,u){
                if(hit(String(u)))this.addEventListener('load',function(){try{send(String(u),this.responseText)}catch(e){}});
                return o.apply(this,arguments);
              };
            })()"""

        /** The first data block of the page that contains one of the marks. */
        const val EMBEDDED = """
            (function(m){
              var s=document.querySelectorAll('script[type="application/json"]');
              for(var i=0;i<s.length;i++){
                var t=s[i].textContent;
                for(var j=0;j<m.length;j++)if(t.indexOf(m[j])>=0)return t;
              }
              return null;
            })(MARKS)"""

        /** All data blocks of the page that contain one of the marks, one per line. */
        const val ALL_EMBEDDED = """
            (function(m){
              var r=[],s=document.querySelectorAll('script[type="application/json"]');
              for(var i=0;i<s.length;i++){
                var t=s[i].textContent;
                for(var j=0;j<m.length;j++)if(t.indexOf(m[j])>=0){r.push(t);break}
              }
              return r.length?r.join('\n'):null;
            })(MARKS)"""

        const val VIEW_STORY = """
            (function(){
              var b=document.querySelectorAll('[role="button"]');
              for(var i=0;i<b.length;i++)
                if(/^(click to view story|view story|(bấm|nhấp|nhấn).{0,12}xem tin)/i.test((b[i].innerText||'').trim())){b[i].click();return}
            })()"""

        const val SCROLL = """
            (function(){
              var n=document.querySelectorAll('[data-e2e="user-post-item"],a[href*="/video/"],a[href*="/photo/"]');
              window.scrollBy(0,-200);
              if(n.length)n[n.length-1].scrollIntoView({block:'end'});
              window.scrollTo(0,document.documentElement.scrollHeight);
            })()"""

        const val HIGHLIGHTS = """
            (function(){
              window.scrollBy(0,300);
              var r=[],seen={},a=document.querySelectorAll('a[href*="/stories/"][href*="profile_highlight"]');
              for(var i=0;i<a.length;i++){
                var m=/\/stories\/(\d+)/.exec(a[i].href),g=a[i].querySelector('img');
                if(!m||seen[m[1]])continue; seen[m[1]]=1;
                r.push({id:m[1],title:(a[i].innerText||a[i].getAttribute('aria-label')||'').trim(),cover:g?g.src:''});
              }
              return r.length?JSON.stringify({list:r}):null;
            })()"""

        const val OPEN_STORY = """
            (function(){
              var e=document.querySelector('[data-e2e="user-avatar"] img,[data-e2e="user-avatar"]');
              if(e)e.click();
            })()"""
    }
}
