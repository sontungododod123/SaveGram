package com.savegram.app

import android.content.Context
import android.content.pm.Signature
import android.net.ConnectivityManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.MediaRepositoryImpl
import com.savegram.app.data.account.AccountStore
import com.savegram.app.data.account.StoredAccount
import com.savegram.app.data.extractor.FacebookExtractor
import com.savegram.app.data.extractor.InstagramApi
import com.savegram.app.data.extractor.InstagramExtractor
import com.savegram.app.data.extractor.TikTokApi
import com.savegram.app.data.extractor.TikTokExtractor
import com.savegram.app.data.extractor.YtDlpFallbackExtractor
import com.savegram.app.data.extractor.YtDlpParser
import com.savegram.app.data.extractor.parseJsonObject
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.net.isHttpOnlyCookie
import com.savegram.app.data.net.isValidCookiePart
import com.savegram.app.data.net.parseCookieHeader
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.data.update.UpdateStep
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SecurityTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun linkParserRejectsPathTraversalAndSpoofedShortLinks() {
        assertNull(LinkParser.parse("https://www.instagram.com/share/..%2Faccounts%2Flogin"))
        assertNull(LinkParser.parse("https://www.instagram.com/share/p/abc%3Fnext=evil"))
        assertNull(LinkParser.parse("https://www.facebook.com/share/..%2Fsettings/"))
        assertNull(LinkParser.parse("https://www.tiktok.com/t/..%2F/"))
        assertNull(LinkParser.parse("https://vm.evil.tiktok.com/ZMabc123/"))
        assertNull(LinkParser.parse("https://fb.watch/..%2F/"))
        assertNull(LinkParser.parse("https://www.instagram.com/../"))
        assertNull(LinkParser.parse("https://www.facebook.com/../"))
        assertNull(LinkParser.parse("https://www.tiktok.com/@.."))
        assertNull(LinkParser.parse("@.."))
        assertNull(LinkParser.parse(".."))

        assertNotNull(LinkParser.parse("https://www.instagram.com/share/p/BAabc123"))
        assertNotNull(LinkParser.parse("https://www.facebook.com/share/r/1AbCdEfG/"))
        assertNotNull(LinkParser.parse("https://www.tiktok.com/t/ZTabc123/"))
        assertNotNull(LinkParser.parse("https://vm.tiktok.com/ZMabc123/"))
    }

    @Test fun shortLinkResolutionDoesNotSendSessionCookies() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = AccountStore(context)
        AccountStore::class.java.getDeclaredField("state\$delegate").apply { isAccessible = true }
            .set(store, lazyOf(MutableStateFlow(listOf(StoredAccount(Platform.INSTAGRAM, "1", "me", "sessionid=SECRET", true)))))
        val jar = SessionCookieJar(store)
        val seenCookies = mutableListOf<String?>()
        val client = OkHttpClient.Builder().cookieJar(jar).addInterceptor { chain ->
            seenCookies += chain.request().header("Cookie")
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_2)
                .code(302)
                .message("Found")
                .header("Location", "https://www.instagram.com/p/C1aB2c3D4e5/")
                .body("".toResponseBody())
                .build()
        }.build()
        val settings = object : SettingsRepository {
            override val settings = MutableStateFlow(AppSettings())
            override suspend fun update(change: (AppSettings) -> AppSettings) = settings.update(change)
        }
        val gate = RequestGate(settings, ApplicationProvider.getApplicationContext())
        val web = WebHost(context, store, jar)
        val igApi = Retrofit.Builder().baseUrl("https://www.instagram.com/").client(client).build().create(InstagramApi::class.java)
        val ttApi = Retrofit.Builder().baseUrl("https://www.tiktok.com/").client(client).build().create(TikTokApi::class.java)
        val repo = MediaRepositoryImpl(
            client,
            TikTokExtractor(ttApi, web, gate),
            InstagramExtractor(igApi, store, jar, gate, web, settings, client),
            FacebookExtractor(store, gate, web, settings, client),
            YtDlpFallbackExtractor(context, jar),
            gate,
        )

        val resolved = repo.resolve("https://www.instagram.com/share/p/BAabc123")
        assertTrue(resolved is LinkTarget.Post)
        assertEquals(listOf<String?>(null), seenCookies)
    }

    @Test fun cookieValidationBlocksInjectionAndMarksHttpOnly() {
        assertTrue(isValidCookiePart("sessionid", "abc123"))
        assertFalse(isValidCookiePart("sessionid", "abc; HttpOnly"))
        assertFalse(isValidCookiePart("sessionid", "abc\r\nSet-Cookie: a=b"))
        assertFalse(isValidCookiePart("sessionid", "abc\tdef"))
        assertFalse(isValidCookiePart("bad;name", "abc"))

        assertEquals(mapOf("sessionid" to "ok", "xs" to "123"), parseCookieHeader("sessionid=ok; evil=a\nb; xs=123; bad\tname=1"))

        assertTrue(isHttpOnlyCookie("sessionid"))
        assertTrue(isHttpOnlyCookie("xs"))
        assertTrue(isHttpOnlyCookie("sid_tt"))
        assertTrue(isHttpOnlyCookie("datr"))
        assertFalse(isHttpOnlyCookie("csrftoken"))
        assertFalse(isHttpOnlyCookie("c_user"))
    }

    @Test fun ytDlpCookiesAndHttpFormatsAreHardened() {
        val netscape = YtDlpFallbackExtractor.formatNetscapeCookies(
            Platform.TIKTOK,
            mapOf("sessionid" to "good", "injected" to "bad\n.evil.com\tTRUE", "bad;k" to "v"),
        )
        assertTrue("sessionid\tgood" in netscape)
        assertFalse("injected" in netscape)
        assertFalse("bad;k" in netscape)

        val cache = temp.newFolder("cache")
        val orphaned = File(cache, "yt12345.txt").apply { writeText("secret") }
        val keep = File(cache, "other.txt").apply { writeText("keep") }
        YtDlpFallbackExtractor.cleanupOrphanedCookieFiles(cache)
        assertFalse(orphaned.exists())
        assertTrue(keep.exists())

        val json = parseJsonObject(
            """{"id":"1","formats":[
                {"format_id":"http_only","url":"http://cdn.example/v.mp4","vcodec":"h264","acodec":"aac","protocol":"http"},
                {"format_id":"https_ok","url":"https://cdn.example/v.mp4","vcodec":"h264","acodec":"aac","protocol":"https"}
            ]}""",
        )
        val target = LinkTarget.Post(Platform.TIKTOK, "1", "demo", "https://www.tiktok.com/@demo/video/1")
        val variants = YtDlpParser.post(json, target)!!.items.single().variants
        assertEquals(listOf("https://cdn.example/v.mp4"), variants.map { it.url })
    }

    @Test fun appUpdaterEnforcesUrlPolicySizeLimitAndNoCookies() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val ghUpdater = AppUpdater(
            context,
            OkHttpClient(),
            "https://github.com/sontungododod123/SaveGram/releases/latest/download/update.json",
            10_000,
        )
        assertTrue(ghUpdater.isAllowedApkUrl("https://github.com/sontungododod123/SaveGram/releases/download/v1.0.11/SaveGram.apk"))
        assertTrue(ghUpdater.isAllowedApkUrl("https://objects.githubusercontent.com/github-production-release-asset/SaveGram.apk"))
        assertFalse(ghUpdater.isAllowedApkUrl("http://github.com/sontungododod123/SaveGram/releases/download/v1.0.11/SaveGram.apk"))
        assertFalse(ghUpdater.isAllowedApkUrl("https://evil.example/SaveGram.apk"))

        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse(
                body = """{"versionCode":10100,"versionName":"1.1.0","url":"${server.url("/app.apk")}",
                    "sha256":"00","size":300000000,"notes":"big"}""",
            ),
        )
        try {
            @Suppress("DEPRECATION")
            shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("aa"))
            shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(
                org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                    android.net.NetworkInfo.DetailedState.CONNECTED,
                    ConnectivityManager.TYPE_WIFI, 0, true, true,
                ),
            )
            val cookieSendingClient = OkHttpClient.Builder().cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {}
                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    listOf(Cookie.Builder().name("sessionid").value("LEAK").domain(url.host).path("/").build())
            }).build()

            val updater = AppUpdater(context, cookieSendingClient, server.url("/update.json").toString(), 10_000)
            updater.check()
            val state = withTimeout(10_000) { updater.pending.first { it?.step == UpdateStep.BROKEN }!! }
            assertEquals(UpdateStep.BROKEN, state.step)
            val recorded = server.takeRequest()
            assertNull(recorded.headers["Cookie"])
            assertEquals("only manifest was requested before rejecting oversized APK", 1, server.requestCount)
        } finally {
            server.close()
        }
    }

    @Test fun appLogRedactsPlatformCookiesWithoutCorruptingProse() {
        val redacted = AppLog.redact("xs=SECRET1; c_user=SECRET2; ds_user_id=SECRET3; datr=SECRET4; fr=SECRET5; sb=SECRET6; rur=SECRET7 pixels=1080 from=demo")
        assertFalse(redacted, "SECRET" in redacted)
        assertTrue(redacted.contains("pixels=1080"))
        assertTrue(redacted.contains("from=demo"))
    }

    @Test fun siteClientBlocksInsecureSchemesAndUntrustedHosts() {
        val client = WebHost.SiteClient(setOf("instagram.com", "meta.com"))
        assertTrue(client.isAllowedUrl(Uri.parse("https://www.instagram.com/accounts/login/")))
        assertTrue(client.isAllowedUrl(Uri.parse("https://accounts.meta.com/")))
        assertFalse(client.isAllowedUrl(Uri.parse("http://www.instagram.com/")))
        assertFalse(client.isAllowedUrl(Uri.parse("javascript:alert(1)")))
        assertFalse(client.isAllowedUrl(Uri.parse("file:///etc/passwd")))
        assertFalse(client.isAllowedUrl(Uri.parse("intent://scan/")))
        assertFalse(client.isAllowedUrl(Uri.parse("https://evil-instagram.com/")))
    }
}
