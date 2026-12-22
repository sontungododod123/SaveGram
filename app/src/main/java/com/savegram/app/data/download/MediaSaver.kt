package com.savegram.app.data.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class SavedFile(val uri: Uri, val name: String, val mime: String)

data class LibraryFile(
    val uri: Uri, val name: String, val type: MediaType, val mime: String, val username: String, val addedAt: Long,
    val size: Long = 0,
    /** 0 when Android does not know them. */
    val width: Int = 0, val height: Int = 0,
)

/** Publishes finished files to the shared gallery and lists or deletes what the app put there. */
@Singleton
class MediaSaver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val resolver = context.contentResolver

    suspend fun publish(file: File, kind: FileKind, task: DownloadTask): SavedFile = withContext(Dispatchers.IO) {
        val config = settings.settings.first()
        val base = FileNamer.name(config.nameTemplate, task.platform, task.username, task.takenAt, task.postId, task.itemIndex)
        val name = "$base.${kind.extension}"
        if (kind == FileKind.JPEG && task.takenAt > 0) writeDate(file, task.takenAt)
        val folder = "${config.folder}/${task.platform.label}/${FileNamer.sanitize(task.username).ifEmpty { "unknown" }}"
        SavedFile(store(file, name, kind.mime, task.type, folder, task.takenAt), name, kind.mime)
    }

    private suspend fun store(file: File, name: String, mime: String, type: MediaType, folder: String, takenAt: Long): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insert(file, name, mime, type, "${root(type)}/$folder", takenAt)
        else copyToPublicFolder(file, name, mime, "${root(type)}/$folder", takenAt)

    /** Saves what the video at [uri] shows at [positionMs] as a photo, in the folder of the same person. */
    suspend fun saveFrame(uri: Uri, positionMs: Long): SavedFile = withContext(Dispatchers.IO) {
        val video = path(uri)?.let(::File) ?: throw IOException("no path for $uri")
        // .../SaveGram/TikTok/name/video.mp4
        val folder = listOf(settings.settings.first().folder, video.parentFile?.parentFile?.name, video.parentFile?.name)
            .joinToString("/") { FileNamer.sanitize(it.orEmpty()).ifEmpty { "unknown" } }
        val retriever = MediaMetadataRetriever()
        val picture = try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(positionMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } finally {
            retriever.release()
        } ?: throw IOException("no picture at $positionMs ms")
        val temp = File.createTempFile("frame", null, context.cacheDir)
        try {
            temp.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            val name = "${FileNamer.sanitize(video.nameWithoutExtension)}_${positionMs}ms.${FileKind.JPEG.extension}"
            SavedFile(store(temp, name, FileKind.JPEG.mime, MediaType.IMAGE, folder, 0), name, FileKind.JPEG.mime)
        } finally {
            temp.delete()
        }
    }

    private fun root(type: MediaType) = when (type) {
        MediaType.IMAGE -> Environment.DIRECTORY_PICTURES
        MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
        MediaType.AUDIO -> Environment.DIRECTORY_MUSIC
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
        val folder = settings.settings.first().folder
        MediaType.entries.flatMap { query(it, folder) }.sortedByDescending { it.addedAt }
    }

    /** The file at [uri], null when it is gone. */
    suspend fun find(uri: Uri): LibraryFile? = withContext(Dispatchers.IO) {
        val type = when (uri.pathSegments.getOrNull(1)) {
            "images" -> MediaType.IMAGE
            "video" -> MediaType.VIDEO
            "audio" -> MediaType.AUDIO
            else -> return@withContext null
        }
        read(uri, type, null, null) { uri }.firstOrNull()
    }

    private fun query(type: MediaType, folder: String): List<LibraryFile> {
        // From Android 10 on, an app without storage permission is shown its own files only, which is the exact list wanted.
        val owned = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val escaped = folder.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val where = if (owned) null else "${MediaStore.MediaColumns.DATA} LIKE ? ESCAPE '\\'"
        val args = if (owned) null else arrayOf("%/$escaped/%")
        return read(collection(type), type, where, args) { ContentUris.withAppendedId(collection(type), it) }
    }

    private fun read(from: Uri, type: MediaType, where: String?, args: Array<String>?, uri: (id: Long) -> Uri): List<LibraryFile> {
        val columns = listOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
        )
        // Older versions of Android refuse the whole question when sound is asked for its width.
        val shape = if (type == MediaType.AUDIO) emptyList() else listOf(MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
        return resolver.query(from, (columns + shape).toTypedArray(), where, args, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val owner = File(c.getString(3).orEmpty()).parentFile?.name.orEmpty()
                    val (width, height) = if (shape.isEmpty()) 0 to 0 else c.getInt(6) to c.getInt(7)
                    add(LibraryFile(uri(c.getLong(0)), c.getString(1).orEmpty(), type, c.getString(2).orEmpty(), owner, c.getLong(4), c.getLong(5), width, height))
                }
            }
        }.orEmpty()
    }

    /** Deleting a file the user already removed elsewhere counts as success. */
    suspend fun delete(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching { resolver.delete(uri, null, null) }.onFailure { AppLog.d("saver", "delete failed", it) }.isSuccess
    }
}
