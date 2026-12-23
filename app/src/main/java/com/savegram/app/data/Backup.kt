package com.savegram.app.data

import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.db.PageDao
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.words
import java.io.InputStream
import java.io.OutputStream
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
data class Restored(val pages: Int, val files: Int)

/**
 * Settings, pinned pages and the list of what was downloaded, for a new phone. Sessions are left out: they belong to this phone
 * and would let anybody in who gets hold of the file.
 */
@OptIn(ExperimentalSerializationApi::class)
class Backup @Inject constructor(
    private val downloads: DownloadDao,
    private val pages: PageDao,
    private val settings: SettingsRepository,
    private val saver: MediaSaver,
) {
    @Serializable
    private data class Content(val savegram: Int, val settings: AppSettings, val pages: List<PinnedPage>, val files: List<DownloadTask>)

    private companion object {
        val NAME = Regex("""(?!\.+$)[\w.-]{1,100}""")
    }

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun write(to: OutputStream) = withContext(Dispatchers.IO) {
        val files = downloads.finished().map { it.copy(url = "", audioUrl = null, thumbnailUrl = null, outputUri = null, words = null) }
        json.encodeToStream(Content(1, settings.settings.first(), pages.all().first(), files), to)
    }

    /**
     * Adds what is not there yet. Throws a [kotlinx.serialization.SerializationException] when [from] is something else.
     * A file may come from anywhere, so nothing in it is taken for the address of a file: those are looked up by name.
     */
    suspend fun read(from: InputStream): Restored = withContext(Dispatchers.IO) {
        val content = json.decodeFromStream<Content>(from)
        settings.update { now -> content.settings.copy(debugLog = now.debugLog, locked = now.locked, searches = now.searches, newsSeen = now.newsSeen, earlierFolders = now.earlierFolders + now.folder).withSearches(content.settings.searches) }

        val free = PinnedPage.MAX - pages.count()
        // The name becomes part of an address that is opened with the person's account.
        val newPages = content.pages.filter { NAME.matches(it.username) && pages.get(it.platform, it.username) == null }.take(free)
        newPages.forEach { pages.put(it) }

        val known = downloads.knownKeys().toSet()
        val here = saver.library().associate { it.name to it.uri.toString() }
        val newFiles = content.files.filter { it.mediaKey !in known }.map {
            it.copy(id = 0, status = DownloadStatus.DONE, error = null, url = "", audioUrl = null, thumbnailUrl = null, outputUri = here[it.fileName], ahead = false,
                thrown = it.thrown && it.fileName !in here, words = words(it.username, it.caption, it.fileName))
        }
        newFiles.chunked(200).forEach { downloads.insert(it) }
        Restored(newPages.size, newFiles.size)
    }
}
