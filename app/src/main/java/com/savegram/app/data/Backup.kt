package com.savegram.app.data

import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.db.PageDao
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.Favourite
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.words
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

/** How much was new in a backup. */
data class Restored(val pages: Int, val files: Int, val accounts: Int = 0)

/** The backup has logins, and the password for them is missing or [wrong]. Nothing was restored yet. */
class NeedsPassword(val wrong: Boolean) : Exception()

/**
 * Settings, pinned pages with their news, the list of what was downloaded and what of it is liked, for a new phone. Logins only go
 * along locked with a password: they would let anybody in who gets hold of the file.
 */
@OptIn(ExperimentalSerializationApi::class)
class Backup @Inject constructor(
    private val downloads: DownloadDao,
    private val pages: PageDao,
    private val settings: SettingsRepository,
    private val saver: MediaSaver,
    private val accounts: AccountRepository,
) {
    @Serializable
    private data class Content(
        val savegram: Int, val settings: AppSettings, val pages: List<PinnedPage>, val files: List<DownloadTask>,
        val changes: List<PageChange> = emptyList(),
        /** Names of the files somebody likes, and since when. */
        val liked: Map<String, Long> = emptyMap(),
        /** The logins, see [seal]. */
        val sealed: String? = null,
    )

    companion object {
        const val MIN_PASSWORD = 8
        private val NAME = Regex("""(?!\.+$)[\w.-]{1,100}""")
        private const val SALT = 16
        private const val IV = 12

        /** Every guess at the password has to take this many rounds as well. */
        private const val ROUNDS = 600_000
    }

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** With a [password], the logins are written as well. */
    suspend fun write(to: OutputStream, password: String? = null) = withContext(Dispatchers.IO) {
        val files = downloads.finished().map { it.copy(url = "", audioUrl = null, thumbnailUrl = null, outputUri = null, words = null) }
        val names = saver.library().associate { it.uri.toString() to it.name }
        val liked = downloads.likes().mapNotNull { like -> names[like.uri]?.let { it to like.addedAt } }.toMap()
        val sealed = password?.let { seal(accounts.sessions(), it) }
        json.encodeToStream(Content(1, settings.settings.first(), pages.all().first(), files, pages.changes().first(), liked, sealed), to)
    }

    /**
     * Adds what is not there yet. Throws a [kotlinx.serialization.SerializationException] when [from] is something else,
     * and [NeedsPassword] when it has logins that the [password] does not open. Those are left out without [withAccounts].
     * A file may come from anywhere, so nothing in it is taken for the address of a file: those are looked up by name.
     */
    suspend fun read(from: InputStream, password: String? = null, withAccounts: Boolean = true): Restored = withContext(Dispatchers.IO) {
        val content = json.decodeFromStream<Content>(from)
        val sessions = content.sealed?.takeIf { withAccounts }?.let { unseal(it, password ?: throw NeedsPassword(wrong = false)) }
        val newAccounts = sessions?.let { accounts.addSessions(it) } ?: 0
        settings.update { now -> content.settings.copy(debugLog = now.debugLog, locked = now.locked, searches = now.searches, newsSeen = now.newsSeen, earlierFolders = now.earlierFolders + now.folder).withSearches(content.settings.searches) }

        val free = PinnedPage.MAX - pages.count()
        // The name becomes part of an address that is opened with the person's account.
        val newPages = content.pages.filter { NAME.matches(it.username) && pages.get(it.platform, it.username) == null }.take(free)
        newPages.forEach { pages.put(it) }
        pages.tell(content.changes.filter { change -> newPages.any { it.isOf(change.platform, change.username) } }.reversed().map { it.copy(id = 0) })

        val known = downloads.knownKeys().toSet()
        val here = saver.library().associate { it.name to it.uri.toString() }
        val newFiles = content.files.filter { it.mediaKey !in known }.map {
            it.copy(id = 0, status = DownloadStatus.DONE, error = null, url = "", audioUrl = null, thumbnailUrl = null, outputUri = here[it.fileName], ahead = false,
                thrown = it.thrown && it.fileName !in here, words = words(it.username, it.caption, it.fileName))
        }
        newFiles.chunked(200).forEach { downloads.insert(it) }
        content.liked.forEach { (name, since) -> here[name]?.let { downloads.favour(Favourite(it, since)) } }
        Restored(newPages.size, newFiles.size, newAccounts)
    }

    /** Salt, IV and [text], locked with [password], as Base64. */
    private fun seal(text: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        return Base64.getEncoder().encodeToString(salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(text.encodeToByteArray()))
    }

    private fun unseal(sealed: String, password: String): String {
        val raw = Base64.getDecoder().decode(sealed)
        require(raw.size > SALT + IV) { "logins cut off" }
        val cipher = cipher(Cipher.DECRYPT_MODE, password, raw.copyOf(SALT), raw.copyOfRange(SALT, SALT + IV))
        return try {
            cipher.doFinal(raw, SALT + IV, raw.size - SALT - IV).decodeToString()
        } catch (_: AEADBadTagException) {
            throw NeedsPassword(wrong = true)
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        // Keyboards write the same accented letter in more than one way.
        val letters = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(letters, salt, ROUNDS, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
    }
}
