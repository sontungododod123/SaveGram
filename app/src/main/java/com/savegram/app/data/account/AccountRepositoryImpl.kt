package com.savegram.app.data.account

import android.webkit.CookieManager
import com.savegram.app.data.extractor.INSTAGRAM_WEB_APP_ID
import com.savegram.app.data.extractor.InstagramApi
import com.savegram.app.data.extractor.TikTokParser
import com.savegram.app.data.extractor.parseJsonObject
import com.savegram.app.data.extractor.str
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.RequestGate
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.WebHost
import com.savegram.app.data.net.homeUrl
import com.savegram.app.data.net.parseCookieHeader
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.AccountRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class AccountRepositoryImpl @Inject constructor(
    private val store: AccountStore,
    private val jar: SessionCookieJar,
    private val gate: RequestGate,
    private val web: WebHost,
    private val instagram: InstagramApi,
) : AccountRepository {
    override val accounts: Flow<List<Account>> = flow {
        emitAll(store.accounts.map { list -> list.map { Account(it.platform, it.userId, it.username, it.active) } })
    }.flowOn(Dispatchers.IO)

    override suspend fun captureLogin(platform: Platform): Boolean = withContext(Dispatchers.IO) {
        val header = CookieManager.getInstance().getCookie(platform.homeUrl).orEmpty()
        val cookies = parseCookieHeader(header)
        if (cookies["sessionid"].isNullOrEmpty()) return@withContext false
        val userId = cookies[if (platform == Platform.INSTAGRAM) "ds_user_id" else "uid_tt"] ?: return@withContext false
        val account = StoredAccount(platform, userId, "${platform.label} ${userId.takeLast(4)}", header, active = true)
        store.save(account)
        switched(platform)
        // The name is only a label in the account list; a failure must not spoil a login that worked.
        val name = try {
            withTimeoutOrNull(NAME_TIMEOUT_MS) { username(platform, userId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("accounts", "no username", e)
            null
        }
        if (name != null) {
            // TikTok's id changes with every login, so the name tells whether this account was already in the list.
            store.accounts.value.filter { it.platform == platform && it.username == name && it.userId != userId }
                .forEach { store.remove(platform, it.userId) }
            store.save(account.copy(username = name))
        }
        true
    }

    private suspend fun username(platform: Platform, userId: String): String? {
        gate.await(platform)
        return if (platform == Platform.INSTAGRAM) {
            val headers = mapOf("X-IG-App-ID" to INSTAGRAM_WEB_APP_ID, "X-Requested-With" to "XMLHttpRequest")
            instagram.user(headers, userId).body()?.string()?.let(::parseJsonObject).str("user", "username")
        } else {
            TikTokParser.viewer(TikTokParser.scope(web.readData(platform.homeUrl)))
        }
    }

    override suspend fun activate(account: Account) = withContext(Dispatchers.IO) {
        store.accounts.value.find { it.platform == account.platform && it.userId == account.userId }?.let {
            store.save(it.copy(active = true))
            switched(account.platform)
        }
        Unit
    }

    override suspend fun logout(account: Account) = withContext(Dispatchers.IO) {
        store.remove(account.platform, account.userId)
        switched(account.platform)
    }

    private companion object {
        /** Shorter than WebHost waits before it shows a page to the person: a label is not worth a CAPTCHA. */
        const val NAME_TIMEOUT_MS = 12_000L
    }

    /** Leaves nothing of the previous identity behind, neither in memory nor in the WebView. */
    private suspend fun switched(platform: Platform) {
        jar.reset(platform)
        gate.reset(platform)
        withContext(Dispatchers.Main) {
            web.closeFeed()
            CookieManager.getInstance().removeAllCookies(null)
            Platform.entries.forEach(web::syncSession)
            CookieManager.getInstance().flush()
        }
    }
}
