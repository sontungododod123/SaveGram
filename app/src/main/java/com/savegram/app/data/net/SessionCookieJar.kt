package com.savegram.app.data.net

import com.savegram.app.data.account.AccountStore
import com.savegram.app.domain.model.Platform
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

val Platform.domain: String
    get() = when (this) {
        Platform.TIKTOK -> "tiktok.com"
        Platform.INSTAGRAM -> "instagram.com"
        Platform.FACEBOOK -> "facebook.com"
    }
val Platform.homeUrl: String get() = "https://www.$domain/"

fun platformOfHost(host: String): Platform? =
    Platform.entries.find { host == it.domain || host.endsWith("." + it.domain) }

/** Splits a "name=value; name=value" header. */
fun parseCookieHeader(header: String?): Map<String, String> = header.orEmpty().split(';').mapNotNull { part ->
    val name = part.substringBefore('=').trim()
    if (name.isEmpty() || '=' !in part) null else name to part.substringAfter('=').trim()
}.toMap()

/**
 * Sends the active account's session to its own site and to nobody else: CDNs and foreign hosts get no cookies.
 * Cookies the site sets along the way (tt_chain_token, csrftoken, ...) live in memory on top of the stored session.
 */
@Singleton
class SessionCookieJar @Inject constructor(private val accounts: AccountStore) : CookieJar {
    private val extra = Platform.entries.associateWith { ConcurrentHashMap<String, String>() }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val platform = platformOfHost(url.host) ?: return
        val now = System.currentTimeMillis()
        cookies.filter { it.name !in IDENTITY && it.expiresAt > now && it.value.isNotEmpty() }
            .forEach { extra.getValue(platform)[it.name] = it.value }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val platform = platformOfHost(url.host) ?: return emptyList()
        if (!url.isHttps) return emptyList()
        return all(platform).mapNotNull { (name, value) ->
            runCatching {
                Cookie.Builder().name(name).value(value).domain(platform.domain).path("/").secure().build()
            }.getOrNull()
        }
    }

    fun all(platform: Platform): Map<String, String> =
        parseCookieHeader(accounts.active(platform)?.cookie) + extra.getValue(platform)

    /** Adopts cookies a WebView or yt-dlp obtained for [platform]; who is logged in is decided by [AccountStore] alone. */
    fun adopt(platform: Platform, cookies: Map<String, String>) {
        extra.getValue(platform).putAll(cookies.filterKeys { it !in IDENTITY })
    }

    fun reset(platform: Platform) = extra.getValue(platform).clear()

    private companion object {
        val IDENTITY = setOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss", "ds_user_id", "c_user", "xs")
    }
}
