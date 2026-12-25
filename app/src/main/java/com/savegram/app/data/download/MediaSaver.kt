package com.savegram.app.data.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.db.Owner
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class SavedFile(val uri: Uri, val name: String, val mime: String)

data class LibraryFile(
    val uri: Uri, val name: String, val type: MediaType, val mime: String, val username: String, val addedAt: Long,
    val size: Long = 0,
    /** 0 when Android does not know them. */
    val width: Int = 0, val height: Int = 0,
    /** Null when nobody knows any more. */
    val platform: Platform? = null,
    /** For a file in the trash: when Android deletes it, in epoch seconds. */
    val expiresAt: Long = 0,
)

/** Publishes finished files to the shared gallery and lists or deletes what the app put there. */
@Singleton
class MediaSaver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val dao: DownloadDao,
) {
    private val resolver = context.contentResolver

    suspend fun publish(file: File, kind: FileKind, task: DownloadTask): SavedFile = withContext(Dispatchers.IO) {
        val config = settings.settings.first()
        val base = FileNamer.name(config.nameTemplate, task.platform, task.username, task.takenAt, task.postId, task.itemIndex)
        val name = "$base.${kind.extension}"
        // All files of a post are from the same second. One apart, gallery apps show them in their order.
        val takenAt = if (task.takenAt > 0) task.takenAt - task.itemIndex.coerceAtLeast(0) else 0
        if (kind == FileKind.JPEG && takenAt > 0) writeDate(file, takenAt)
        SavedFile(store(file, name, kind.mime, task.type, takenAt), name, kind.mime)
    }

    private suspend fun store(file: File, name: String, mime: String, type: MediaType, takenAt: Long): Uri {
        val path = folder(type)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return copyToPublicFolder(file, name, mime, path, takenAt)
        return try {
            insert(file, name, mime, type, path, takenAt)
        } catch (e: IllegalStateException) {
            // Android numbers files of the same name itself, but gives up after about 32.
            AppLog.d("saver", "no name left for $name", e)
            insert(file, "${name.substringBeforeLast('.')}_${System.currentTimeMillis()}.${name.substringAfterLast('.')}", mime, type, path, takenAt)
        }
    }

    /** Saves what the video at [uri] shows at [positionMs] as a photo. */
    suspend fun saveFrame(uri: Uri, positionMs: Long): SavedFile = derive(uri, "_${positionMs}ms", FileKind.JPEG, MediaType.IMAGE) { file ->
        val retriever = MediaMetadataRetriever()
        val picture = try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(positionMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } finally {
            retriever.release()
        } ?: throw IOException("no picture at $positionMs ms")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    /** Saves the sound of the video at [uri] on its own. */
    suspend fun saveSound(uri: Uri): SavedFile = derive(uri, "", FileKind.M4A, MediaType.AUDIO) { Remuxer.sound(context, uri, it) }

    /** Saves the video at [uri] once more without its sound. */
    suspend fun saveSilent(uri: Uri): SavedFile = derive(uri, "_muted", FileKind.MP4, MediaType.VIDEO) { Remuxer.silent(context, uri, it) }

    /** Saves the part between two times, in microseconds, as another video. See [Remuxer.cut]. */
    suspend fun saveCut(uri: Uri, frames: Frames, from: Long, to: Long): SavedFile =
        derive(uri, "_${from / 1000}-${to / 1000}ms", FileKind.MP4, MediaType.VIDEO) { Remuxer.cut(context, uri, frames, from, to, it) }

    /** [count] small pictures from all over the video at [uri], which is [length] microseconds long, each as soon as it is there. */
    suspend fun pictures(uri: Uri, length: Long, count: Int, onPicture: (index: Int, picture: Bitmap) -> Unit) = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            repeat(count) { index ->
                ensureActive()
                val time = length * (2 * index + 1) / (2 * count)
                val picture = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) retriever.getFrameAtTime(time)
                    else retriever.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 200, 200)
                picture?.let { onPicture(index, it) }
            }
        } finally {
            retriever.release()
        }
    }

    suspend fun frames(uri: Uri): Frames = withContext(Dispatchers.IO) { Remuxer.frames(context, uri) }

    /** Saves something made of the file at [uri]. Its name starts like that one, which tells whose it is. [make] writes it into a temporary file. */
    private suspend fun derive(uri: Uri, suffix: String, kind: FileKind, type: MediaType, make: (File) -> Unit): SavedFile = withContext(Dispatchers.IO) {
        val source = path(uri)?.let(::File) ?: throw IOException("no path for $uri")
        val temp = File.createTempFile("made", null, context.cacheDir)
        try {
            make(temp)
            ensureActive() // whoever left in the meantime does not want it any more
            val name = "${FileNamer.sanitize(source.nameWithoutExtension)}$suffix.${kind.extension}"
            SavedFile(store(temp, name, kind.mime, type, 0), name, kind.mime)
        } finally {
            temp.delete()
        }
    }

    /** One for everything, so that a backup app has a single folder to be told about. Only DCIM takes photos and videos on every Android. */
    private suspend fun folder(type: MediaType) =
        "${if (type == MediaType.AUDIO) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_DCIM}/${settings.settings.first().folder}"

    /**
     * Moves what versions before 1.0.22 saved in a folder for each person into the one for all. The files keep their address in the gallery.
     * A file stays where it is when nothing but its folder tells whose it is.
     * shortcut: Android 9 and older keep the old folders, as files have to be moved by hand there; do that if somebody asks.
     */
    suspend fun gather() = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext
        val owners = Owners(dao.owners())
        MediaType.entries.forEach { type ->
            val values = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, folder(type)) }
            val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATA)
            val old = ask { resolver.query(collection(type), columns, null, null, null) }?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection(type), c.getLong(0))
                        val owner = ownerByFolder(c.getString(2)) ?: continue
                        if (owners.of(uri, c.getString(1).orEmpty()) == owner) add(uri)
                    }
                }
            }.orEmpty()
            old.forEach { uri ->
                ensureActive()
                runCatching { resolver.update(uri, values, null, null) }.onFailure { AppLog.d("saver", "not moved", it) }
            }
        }
    }

    /** .../SaveGram/TikTok/name/video.mp4, the way it was before version 1.0.22. */
    private fun ownerByFolder(path: String?): Pair<Platform, String>? {
        val folder = File(path.orEmpty()).parentFile ?: return null
        return Platform.entries.find { it.label == folder.parentFile?.name }?.let { it to folder.name }
    }

    /** Tells whose a file is from what was written down when it was downloaded, or else from its name. */
    private inner class Owners(rows: List<Owner>) {
        private val byPlace = rows.filter { it.outputUri != null }.associateBy { place(it.outputUri!!.toUri()) }
        private val byName = rows.associateBy { it.base }
        private val Owner.base get() = fileName.substringBeforeLast('.')

        fun of(uri: Uri, name: String): Pair<Platform, String>? {
            // Android may number its files anew, so the name has to fit too. What was made of a file has a longer name than that file.
            val row = byPlace[place(uri)]?.takeIf { name.startsWith(it.base) } ?: name.indices.reversed().firstNotNullOfOrNull { byName[name.take(it + 1)] }
            val (platform, username) = row?.let { it.platform to it.username } ?: FileNamer.owner(name) ?: return null
            return platform to FileNamer.sanitize(username).ifEmpty { "unknown" }
        }
    }

    private fun collection(type: MediaType): Uri = when (type) {
        MediaType.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaType.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        MediaType.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insert(file: File, name: String, mime: String, type: MediaType, folder: String, takenAt: Long): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, takenAt * 1000)
        }
        val uri = resolver.insert(collection(type), values) ?: throw IOException("MediaStore refused $folder")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("cannot write $uri")
            out.use { target -> file.inputStream().use { it.copyTo(target, 64 * 1024) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null) // never leave a half-written file in the gallery
            throw e
        }
        if (takenAt > 0) {
            // Best effort: some versions do not let apps touch the date of shared files.
            runCatching { path(uri)?.let { File(it).setLastModified(takenAt * 1000) } }
        }
        return uri
    }

    @Suppress("DEPRECATION") // the only way before Android 10
    private suspend fun copyToPublicFolder(file: File, name: String, mime: String, folder: String, takenAt: Long): Uri {
        val dir = File(Environment.getExternalStorageDirectory(), folder)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
        val target = generateSequence(0) { it + 1 }
            .map { File(dir, if (it == 0) name else "$base ($it).$ext") }.first { !it.exists() }
        try {
            file.copyTo(target)
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        if (takenAt > 0) target.setLastModified(takenAt * 1000)
        return suspendCancellableCoroutine { done ->
            MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime)) { _, uri ->
                done.resume(uri ?: Uri.fromFile(target))
            }
        }
    }

    private fun writeDate(file: File, takenAt: Long) {
        runCatching {
            val local = Instant.ofEpochSecond(takenAt).atZone(ZoneId.systemDefault())
            ExifInterface(file).apply {
                if (getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null) return
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss").format(local))
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, DateTimeFormatter.ofPattern("xxx").format(local))
                saveAttributes()
            }
        }.onFailure { AppLog.d("saver", "EXIF not written", it) }
    }

    private fun path(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Newest first. Comes from the gallery itself, so it survives clearing the history. */
    suspend fun library(): List<LibraryFile> = withContext(Dispatchers.IO) {
        val folders = settings.settings.first().run { listOf(folder) + earlierFolders }.distinct()
        val owners = Owners(dao.owners())
        MediaType.entries.flatMap { query(it, folders, owners) }.sortedByDescending { it.addedAt }
    }

    /** Whether a deleted file can wait in Android's trash. */
    val hasTrash: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** What the app has put into Android's trash, what goes first at the top. */
    suspend fun trash(): List<LibraryFile> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext emptyList()
        val owners = Owners(dao.owners())
        MediaType.entries.flatMap { type -> read(collection(type), type, null, null, owners, trash = true) { ContentUris.withAppendedId(collection(type), it) } }.sortedBy { it.expiresAt }
    }

    /**
     * Puts a file of this app into Android's trash, or takes it [out] again. Android asks nobody about files an app made itself, and deletes
     * them for good after 30 days. False when that did not work.
     */
    suspend fun trash(uri: Uri, out: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext false
        runCatching {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (out) 0 else 1) }
            resolver.update(uri, values, Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }) > 0
        }.onFailure { AppLog.d("saver", "trash refused", it) }.getOrDefault(false)
    }

    /** Whether the gallery still has the file at [uri]. When it does not say, the file is taken to be there. */
    fun isThere(uri: Uri): Boolean = try {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } ?: true
    } catch (_: SecurityException) {
        true
    }

    /** The [place]s of all files that are on the phone and that the app may see. Null when the gallery does not answer. */
    suspend fun present(): Set<String>? = withContext(Dispatchers.IO) {
        MediaType.entries.flatMapTo(mutableSetOf()) { type ->
            val collection = collection(type)
            ask { resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), null, null, null) }?.use { c ->
                buildList { while (c.moveToNext()) add(place(ContentUris.withAppendedId(collection, c.getLong(0)))) }
            } ?: return@withContext null
        }
    }

    /** Kind and number, as in "images/12". The rest of the address can be written in more than one way. */
    fun place(uri: Uri): String = "${uri.pathSegments.getOrNull(1)}/${uri.lastPathSegment}"

    /** The file at [uri], null when it is gone. */
    suspend fun find(uri: Uri): LibraryFile? = withContext(Dispatchers.IO) {
        val type = when (uri.pathSegments.getOrNull(1)) {
            "images" -> MediaType.IMAGE
            "video" -> MediaType.VIDEO
            "audio" -> MediaType.AUDIO
            else -> return@withContext null
        }
        read(uri, type, null, null, Owners(dao.owners())) { uri }.firstOrNull()
    }

    private fun query(type: MediaType, folders: List<String>, owners: Owners): List<LibraryFile> {
        // From Android 10 on, an app without storage permission is shown its own files only, which is the exact list wanted.
        val owned = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val where = if (owned) null else folders.joinToString(" OR ") { "${MediaStore.MediaColumns.DATA} LIKE ? ESCAPE '\\'" }
        val args = if (owned) null else folders.map { "%/" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "/%" }.toTypedArray()
        return read(collection(type), type, where, args, owners) { ContentUris.withAppendedId(collection(type), it) }
    }

    /** Before Android 10 the gallery only answers with the storage permission. Without it nothing can have been saved either. */
    private fun ask(query: () -> Cursor?): Cursor? = try {
        query()
    } catch (e: SecurityException) {
        AppLog.d("saver", "gallery refused", e)
        null
    }

    private fun read(from: Uri, type: MediaType, where: String?, args: Array<String>?, owners: Owners, trash: Boolean = false, uri: (id: Long) -> Uri): List<LibraryFile> {
        val columns = listOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
        )
        // Older versions of Android refuse the whole question when sound is asked for its width.
        val shape = if (type == MediaType.AUDIO) emptyList() else listOf(MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
        return ask {
            if (trash && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val only = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
                resolver.query(from, (columns + shape + MediaStore.MediaColumns.DATE_EXPIRES).toTypedArray(), only, null)
            } else {
                resolver.query(from, (columns + shape).toTypedArray(), where, args, null)
            }
        }?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val address = uri(c.getLong(0))
                    val name = c.getString(1).orEmpty()
                    val owner = ownerByFolder(c.getString(3)) ?: owners.of(address, name)
                    val username = owner?.second ?: File(c.getString(3).orEmpty()).parentFile?.name.orEmpty()
                    val (width, height) = if (shape.isEmpty()) 0 to 0 else c.getInt(6) to c.getInt(7)
                    val expires = if (trash) c.getLong(columns.size + shape.size) else 0
                    add(LibraryFile(address, name, type, c.getString(2).orEmpty(), username, c.getLong(4), c.getLong(5), width, height, owner?.first, expires))
                }
            }
        }.orEmpty()
    }

    /** Deleting a file the user already removed elsewhere counts as success. */
    suspend fun delete(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            // Android 9 and older take a sound off the list and leave the file.
            val file = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) path(uri) else null
            resolver.delete(uri, null, null)
            file?.let { File(it).delete() }
        }.onFailure { AppLog.d("saver", "delete failed", it) }.isSuccess
    }
}
