package com.savegram.app.data.net

import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.Platform
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object Http {
    /** The same for API calls, TikTok pages and downloads. Only the Instagram login page gets the phone's own. */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"

    private fun String.matchesDomain(domain: String) = this == domain || endsWith(".$domain")

    private val headers = Interceptor { chain ->
        val request = chain.request()
        val host = request.url.host.lowercase()
        val platform = platformOfHost(host)
        val referer = when {
            platform == Platform.TIKTOK || host.matchesDomain("tiktokcdn.com") -> "https://www.tiktok.com/"
            platform == Platform.INSTAGRAM || host.matchesDomain("cdninstagram.com") || host.matchesDomain("fbcdn.net") ->
                "https://www.instagram.com/"
            platform == Platform.FACEBOOK -> "https://www.facebook.com/"
            else -> null
        }
        chain.proceed(
            request.newBuilder().apply {
                header("User-Agent", USER_AGENT)
                if (request.header("Accept-Language") == null) header("Accept-Language", "en-US,en;q=0.9")
                if (referer != null && request.header("Referer") == null) header("Referer", referer)
            }.build(),
        )
    }

    private val log = Interceptor { chain ->
        val request = chain.request()
        val label = "${request.method} ${request.url.host}${request.url.encodedPath}"
        try {
            chain.proceed(request).also { AppLog.d("http", "$label -> ${it.code}") }
        } catch (e: Exception) {
            AppLog.d("http", "$label failed", e)
            throw e
        }
    }

    fun client(jar: SessionCookieJar): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .addInterceptor(headers)
        .addInterceptor(log)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
