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

private val COOKIE_NAME = Regex("""^[A-Za-z0-9!#$%&'*+\-.^_`|~]+$""")
private val HTTP_ONLY_COOKIES = setOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "xs", "datr", "sb", "fr")

fun isValidCookiePart(name: String, value: String): Boolean =
    COOKIE_NAME.matches(name) && value.none { it == ';' || it == '\r' || it == '\n' || it == '\t' || it == '\u0000' }

fun isHttpOnlyCookie(name: String): Boolean = name.lowercase() in HTTP_ONLY_COOKIES

/** Splits a "name=value; name=value" header, dropping invalid or injection-prone entries. */
fun parseCookieHeader(header: String?): Map<String, String> = header.orEmpty().split(';').mapNotNull { part ->
    val name = part.substringBefore('=').trim()
    val value = part.substringAfter('=', "").trim()
    if (name.isEmpty() || '=' !in part || !isValidCookiePart(name, value)) null else name to value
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
        cookies.filter { it.name !in IDENTITY && it.expiresAt > now && it.value.isNotEmpty() && isValidCookiePart(it.name, it.value) }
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
        extra.getValue(platform).putAll(cookies.filter { (k, v) -> k !in IDENTITY && isValidCookiePart(k, v) })
    }

    fun reset(platform: Platform) = extra.getValue(platform).clear()

    private companion object {
        val IDENTITY = setOf("sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt", "uid_tt_ss", "ds_user_id", "c_user", "xs")
    }
}
